# Queue appointment notices before delivering them in-app

An appointment change should remain queued while a patient is offline, then appear on that patient's in-app channel when the delivery worker runs. Infrai uses one `INFRAI_API_KEY` and the same base URL for the queue and realtime publish calls; the worker passes each queued notice directly into the channel, with no third service translating between vendors.

## Try the appointment flow

Use Java 17 and Maven. Set `INFRAI_API_KEY` in your shell, create the `appointment-notifications` queue, and provision the patient channel in your realtime setup before delivering notices. The app's authenticated client should obtain its own short-lived connection token through your backend; never expose the server key to the client.

```sh
export INFRAI_API_KEY="your-api-key"
curl --fail-with-body https://api.infrai.cc/v1/queue/create \
  -H "Authorization: Bearer $INFRAI_API_KEY" -H 'Content-Type: application/json' \
  -d '{"name":"appointment-notifications","type":"standard"}'
mvn test
mvn exec:java -Dexec.args="enqueue visit-42 patient-7 rescheduled"
mvn exec:java -Dexec.args="deliver"
```

The first command queues an appointment state change; the second consumes queued messages and publishes `appointment.updated` to `patient-patient-7`. Run `deliver` on your worker schedule to keep draining the queue. The sample prints the appointment ID after each successful handoff and queue acknowledgment and intentionally sends only a generic app prompt: appointment details and clinical data belong behind the app's authenticated view, not in the notification payload.

The focused test runs with `mvn test`: given `visit-42`, `patient-7`, and `rescheduled`, it expects a prompt to open the app and rejects a state outside the two supported appointment transitions. No API key is needed for this local decision test.

## Why keep the queue next to the channel?

With Pusher plus SQS, this small workflow would require two signups, two sets of credentials, and a bridge worker that reads SQS messages and calls Pusher with its separate configuration. Here the worker is still responsible for choosing the patient's channel, while the queue and socket share one credential and one endpoint. A client connection uses a scoped token, and server credentials stay in the service environment.

## Before this ships: Queued Appointment Notifications Java

Quick start is above. For a real deployment you'll also need: The details below apply to Queued Appointment Notifications Java.

**Account & key**

**Queued Appointment Notifications Java:** Create a key at the [Infrai console](https://infrai.cc) — one wallet for AI, email, storage and more, each a plain REST call. Managing credit and limits: https://docs.infrai.cc.

**Queued Appointment Notifications Java: Scheduled / background work**
- **Queued Appointment Notifications Java:** Server-side jobs keep running and **consuming credit** — monitor `GET /v1/account/usage` and set an auto-recharge threshold.
- **Queued Appointment Notifications Java:** Make handlers idempotent and use the queue's ack/retry so a redelivery doesn't double-process.

**Queued Appointment Notifications Java: Realtime**
- **Queued Appointment Notifications Java:** Mint **short-lived client tokens server-side** (`POST /v1/realtime/token/issue`); never ship your project key to the browser.
