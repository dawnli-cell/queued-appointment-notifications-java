package example.health;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

public final class AppointmentNotifications {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String QUEUE = "appointment-notifications";
    private final InfraiTransport api;

    AppointmentNotifications(InfraiTransport api) { this.api = api; }

    static Map<String, String> notice(String appointmentId, String patientId, String state) {
        if (!state.equals("confirmed") && !state.equals("rescheduled"))
            throw new IllegalArgumentException("State must be confirmed or rescheduled");
        if (appointmentId.isBlank() || patientId.isBlank())
            throw new IllegalArgumentException("Appointment and patient IDs are required");
        return Map.of("appointment_id", appointmentId, "patient_id", patientId,
                "state", state, "message", state.equals("confirmed")
                        ? "Your appointment is confirmed. Open the app for details."
                        : "Your appointment time changed. Open the app for details.");
    }

    void enqueue(String appointmentId, String patientId, String state) throws Exception {
        Map<String, String> payload = notice(appointmentId, patientId, state);
        api.post("/v1/queue/publish", Map.of("queue", QUEUE, "payload", payload), "appointment:" + appointmentId + ":" + state);
        System.out.println("Queued appointment " + appointmentId + " for patient " + patientId);
    }

    void deliver() throws Exception {
        JsonNode data = api.post("/v1/queue/consume", Map.of("queue", QUEUE, "max_messages", 10, "visibility_timeout", 60), null);
        JsonNode messages = data.path("items");
        if (!messages.isArray()) throw new IllegalStateException("Expected queue items array");
        for (JsonNode item : messages) {
            JsonNode payload = item.path("body");
            if (payload.isTextual()) payload = JSON.readTree(payload.asText());
            String appointmentId = payload.path("appointment_id").asText();
            String patientId = payload.path("patient_id").asText();
            String state = payload.path("state").asText();
            Map<String, String> safe = notice(appointmentId, patientId, state);
            api.post("/v1/realtime/publish", Map.of("channel", "patient-" + patientId,
                    "event", "appointment.updated", "data", safe),
                    "appointment:" + appointmentId + ":" + state);
            api.post("/v1/queue/ack", Map.of("queue", QUEUE,
                    "receipt_handle", item.path("receipt_handle").asText()), null);
            System.out.println("Delivered appointment " + appointmentId + " to patient channel");
        }
    }

    public static void main(String[] args) throws Exception {
        String key = System.getenv("INFRAI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalArgumentException("Set INFRAI_API_KEY");
        // The same key and base URL back the durable queue and the realtime channel.
        AppointmentNotifications service = new AppointmentNotifications(
                new InfraiTransport(key, InfraiTransport.BASE_URL));
        try {
            if (args.length == 4 && args[0].equals("enqueue")) service.enqueue(args[1], args[2], args[3]);
            else if (args.length == 1 && args[0].equals("deliver")) service.deliver();
            else throw new IllegalArgumentException("Use enqueue <appointment-id> <patient-id> <confirmed|rescheduled> or deliver");
        } catch (InfraiTransport.ApiRejection rejected) {
            System.err.println("Request rejected (HTTP " + rejected.status + "): " + rejected.code);
            System.exit(rejected.status >= 400 && rejected.status < 500 ? 2 : 1);
        }
    }
}
