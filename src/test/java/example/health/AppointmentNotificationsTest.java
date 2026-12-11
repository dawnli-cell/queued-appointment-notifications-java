package example.health;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import com.fasterxml.jackson.databind.ObjectMapper;

class AppointmentNotificationsTest {
    @Test void rescheduleOnlySendsAnAppPrompt() {
        var notice = AppointmentNotifications.notice("visit-42", "patient-7", "rescheduled");
        assertEquals("Your appointment time changed. Open the app for details.", notice.get("message"));
        assertEquals("patient-7", notice.get("patient_id"));
        assertFalse(notice.containsKey("diagnosis"));
        assertThrows(IllegalArgumentException.class,
                () -> AppointmentNotifications.notice("visit-42", "patient-7", "cancelled"));
    }

    @Test void acknowledgesOnlyAfterSuccessfulDelivery() throws Exception {
        for (boolean publishSucceeds : new boolean[] {true, false}) {
            var requests = new ArrayList<String>();
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                var body = new ObjectMapper().readTree(exchange.getRequestBody());
                requests.add(path);
                String response;
                int status = 200;
                if (path.endsWith("consume")) {
                    response = """
                        {"ok":true,"data":{"items":[{"message_id":"m1","body":{
                        "appointment_id":"visit-42","patient_id":"patient-7","state":"rescheduled"},
                        "receipt_handle":"receipt-1"}]}}
                        """;
                } else if (path.endsWith("publish")) {
                    assertEquals("patient-patient-7", body.path("channel").asText());
                    assertEquals("appointment.updated", body.path("event").asText());
                    status = publishSucceeds ? 200 : 400;
                    response = publishSucceeds ? "{\"ok\":true,\"data\":{}}"
                            : "{\"ok\":false,\"error\":{\"code\":\"REJECTED\"}}";
                } else {
                    assertEquals("/v1/queue/ack", path);
                    assertEquals("appointment-notifications", body.path("queue").asText());
                    assertEquals("receipt-1", body.path("receipt_handle").asText());
                    response = "{\"ok\":true,\"data\":{\"acked\":true}}";
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                try (var out = exchange.getResponseBody()) { out.write(bytes); }
            });
            server.start();
            try {
                var service = new AppointmentNotifications(new InfraiTransport("test-key",
                        "http://127.0.0.1:" + server.getAddress().getPort()));
                if (publishSucceeds) service.deliver();
                else assertThrows(InfraiTransport.ApiRejection.class, service::deliver);
                assertEquals(publishSucceeds
                        ? java.util.List.of("/v1/queue/consume", "/v1/realtime/publish", "/v1/queue/ack")
                        : java.util.List.of("/v1/queue/consume", "/v1/realtime/publish"), requests);
            } finally { server.stop(0); }
        }
    }
}
