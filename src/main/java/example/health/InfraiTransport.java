package example.health;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

final class InfraiTransport {
    static final String BASE_URL = "https://api.infrai.cc";
    private final String key;
    private final String baseUrl;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    InfraiTransport(String key, String baseUrl) {
        this.key = key;
        this.baseUrl = baseUrl;
    }

    JsonNode post(String path, Object body, String requestId) throws Exception {
        String content = json.writeValueAsString(body);
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(content));
            if (requestId != null) builder.header("Idempotency-Key", requestId);
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode envelope = json.readTree(response.body());
            if (response.statusCode() == 429 && attempt < 3) {
                long delay = Math.min(8000L, 500L << attempt);
                String retryAfter = response.headers().firstValue("Retry-After").orElse("");
                try { delay = Math.max(delay, Math.min(30000L, Long.parseLong(retryAfter) * 1000L)); }
                catch (NumberFormatException ignored) { }
                Thread.sleep(delay);
                continue;
            }
            if (!envelope.path("ok").asBoolean(false)) {
                JsonNode error = envelope.path("error");
                throw new ApiRejection(response.statusCode(), error.path("code").asText("UNKNOWN"), error.toString());
            }
            if (response.statusCode() >= 500) throw new IOException("Infrai HTTP " + response.statusCode());
            return envelope.path("data");
        }
        throw new IOException("Request retry limit reached");
    }

    static final class ApiRejection extends RuntimeException {
        final int status;
        final String code;

        ApiRejection(int status, String code, String detail) {
            super(detail);
            this.status = status;
            this.code = code;
        }
    }
}
