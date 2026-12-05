package com.garbigo.auth.controller;

import com.garbigo.auth.settings.RuntimeSettingsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The admin dashboard's way to every service's settings. The app only ever talks to this service: it checks that the
 * person is an administrator (/admin/** is ADMIN only), then forwards to the service's /internal/settings with the key
 * every service shares. The auth service's own settings are handled here directly.
 * Answers with { success, message, data }, the same as each service.
 */
@RestController
@RequestMapping("/admin/services")
public class ServiceSettingsGatewayController {

    private static final Map<String, String> NAMES = Map.of(
            "auth", "Auth service",
            "collection", "Collection service",
            "messenger", "Messenger service",
            "wallet", "Wallet service",
            "c2b", "C2B Hakikisha service");

    private final RuntimeSettingsService local;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    // Where each service runs. Set COLLECTION_SERVICE_URL, MESSENGER_SERVICE_URL, WALLET_SERVICE_URL and C2B_SERVICE_URL in .env when they are not on these ports.
    @Value("${gateway.services.collection-url:http://localhost:8081}")
    private String collectionUrl;

    @Value("${gateway.services.messenger-url:http://localhost:8082}")
    private String messengerUrl;

    @Value("${gateway.services.wallet-url:http://localhost:8084}")
    private String walletUrl;

    @Value("${gateway.services.c2b-url:http://localhost:8090}")
    private String c2bUrl;

    @Value("${internal.api-key:}")
    private String serviceKey;

    public ServiceSettingsGatewayController(RuntimeSettingsService local) {
        this.local = local;
    }

    @GetMapping("/{id}/settings")
    public ResponseEntity<?> list(@PathVariable String id) {
        if ("auth".equals(id)) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("service", local.info());
            data.put("settings", local.view());
            return reply(HttpStatus.OK, true, "Settings retrieved", data);
        }
        return forward("GET", id, "", null, null);
    }

    @PutMapping("/{id}/settings/{key:.+}")
    public ResponseEntity<?> update(@PathVariable String id, @PathVariable String key, @RequestBody Map<String, Object> body,
                                    Authentication auth) {
        if ("auth".equals(id)) {
            try {
                Object value = body == null ? null : body.get("value");
                return reply(HttpStatus.OK, true, "Setting saved", local.update(key, value == null ? null : String.valueOf(value), actor(auth)));
            } catch (IllegalArgumentException | IllegalStateException e) {
                return reply(HttpStatus.BAD_REQUEST, false, e.getMessage(), null);
            }
        }
        Object value = body == null ? null : body.get("value");
        return forward("PUT", id, "/" + encode(key), "{\"value\":" + json(value == null ? "" : String.valueOf(value)) + "}", actor(auth));
    }

    @DeleteMapping("/{id}/settings/{key:.+}")
    public ResponseEntity<?> reset(@PathVariable String id, @PathVariable String key, Authentication auth) {
        if ("auth".equals(id)) {
            try {
                return reply(HttpStatus.OK, true, "Setting reset to the .env value", local.reset(key, actor(auth)));
            } catch (IllegalArgumentException e) {
                return reply(HttpStatus.BAD_REQUEST, false, e.getMessage(), null);
            }
        }
        return forward("DELETE", id, "/" + encode(key), null, actor(auth));
    }

    // ------------------------------------------------------------------------------------------------ forwarding

    private ResponseEntity<?> forward(String method, String id, String path, String body, String actor) {
        String base = baseOf(id);
        String name = NAMES.getOrDefault(id, id);
        if (base == null) {
            return reply(HttpStatus.NOT_FOUND, false, "There is no service called " + id + ".", null);
        }
        if (serviceKey == null || serviceKey.isBlank()) {
            return reply(HttpStatus.SERVICE_UNAVAILABLE, false, "INTERNAL_API_KEY is not set in the auth service's .env, so the other services cannot be reached.", null);
        }
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(trim(base) + "/internal/settings" + path))
                    .timeout(Duration.ofSeconds(8))
                    .header("X-Internal-Api-Key", serviceKey)
                    .header("Accept", "application/json");
            if (actor != null) {
                request.header("X-Actor", actor);
            }
            if (body != null) {
                request.header("Content-Type", "application/json");
            }
            HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
            HttpResponse<String> response = client.send(request.method(method, publisher).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            String text = response.body() == null ? "" : response.body();
            if (text.isBlank() || !text.trim().startsWith("{")) {
                String message = status == 404 || status == 401 || status == 403
                        ? name + " did not accept the request. Check that INTERNAL_API_KEY is the same in both .env files and that the service is up to date."
                        : name + " answered with status " + status + ".";
                return reply(HttpStatus.BAD_GATEWAY, false, message, null);
            }
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(text);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return reply(HttpStatus.BAD_GATEWAY, false, name + " did not answer.", null);
        } catch (Exception e) {
            return reply(HttpStatus.BAD_GATEWAY, false, name + " did not answer. Is it running?", null);
        }
    }

    private String baseOf(String id) {
        return switch (id) {
            case "collection" -> collectionUrl;
            case "messenger" -> messengerUrl;
            case "wallet" -> walletUrl;
            case "c2b" -> c2bUrl;
            default -> null;
        };
    }

    private static String trim(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private static String encode(String key) {
        return URLEncoder.encode(key, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String actor(Authentication auth) {
        return auth == null || auth.getName() == null ? "an administrator" : auth.getName();
    }

    private static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    private static ResponseEntity<Map<String, Object>> reply(HttpStatus status, boolean success, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", success);
        body.put("message", message);
        body.put("data", data);
        return ResponseEntity.status(status).body(body);
    }
}
