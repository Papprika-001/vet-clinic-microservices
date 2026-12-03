
package ru.vetclinic.gateway;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
public class GatewayProxyController {

    private static final Logger log = LoggerFactory.getLogger(GatewayProxyController.class);
    private static final MediaType PROBLEM_JSON = MediaType.parseMediaType("application/problem+json");
    private final RestClient restClient = RestClient.create();

    private final String catalogUrl;
    private final String patientUrl;
    private final String appointmentUrl;
    private final String billingUrl;
    private final String notificationUrl;

    public GatewayProxyController(
            @Value("${gateway.routes.catalog}") String catalogUrl,
            @Value("${gateway.routes.patient}") String patientUrl,
            @Value("${gateway.routes.appointment}") String appointmentUrl,
            @Value("${gateway.routes.billing}") String billingUrl,
            @Value("${gateway.routes.notification}") String notificationUrl) {
        this.catalogUrl = catalogUrl;
        this.patientUrl = patientUrl;
        this.appointmentUrl = appointmentUrl;
        this.billingUrl = billingUrl;
        this.notificationUrl = notificationUrl;
    }

    @RequestMapping("/api/v1/**")
    public ResponseEntity<byte[]> proxy(HttpServletRequest request,
                                        @RequestBody(required = false) byte[] body) {
        String path = request.getRequestURI();
        String query = request.getQueryString();
        String targetBase = resolveTarget(path);
        if (targetBase == null) {
            return problem(HttpStatus.NOT_FOUND, "Маршрут не найден", "Неизвестный путь: " + path, path);
        }

        // Мок проверки JWT (Keycloak): каталог и вебхук шлюза открыты, остальные требуют Bearer-токен
        boolean publicRoute = path.startsWith("/api/v1/catalog") || path.equals("/api/v1/payments/webhook");
        String userId = "a1b2c3d4-1111-2222-3333-444455556666";
        String userRole = "OWNER";

        if (!publicRoute) {
            String auth = request.getHeader("Authorization");
            if (auth == null || !auth.startsWith("Bearer ")) {
                return problem(HttpStatus.UNAUTHORIZED, "Требуется авторизация",
                        "Передайте заголовок Authorization: Bearer demo-owner-token (или demo-vet-token)", path);
            }
            String token = auth.substring("Bearer ".length()).trim();
            if ("demo-vet-token".equals(token)) {
                userId = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
                userRole = "VET";
            } else if ("demo-admin-token".equals(token)) {
                userRole = "ADMIN";
            }
        }

        String targetUrl = targetBase + path + (query != null ? "?" + query : "");
        log.info("Gateway proxy: {} {} -> {} (role={})", request.getMethod(), path, targetUrl, userRole);
        HttpMethod method = HttpMethod.valueOf(request.getMethod());

        try {
            RestClient.RequestBodySpec spec = restClient.method(method).uri(targetUrl)
                    .header("X-User-Id", userId)
                    .header("X-User-Role", userRole);

            String idempotencyKey = request.getHeader("Idempotency-Key");
            if (idempotencyKey != null) {
                spec = spec.header("Idempotency-Key", idempotencyKey);
            }
            String contentType = request.getContentType();
            if (contentType != null) {
                spec = spec.header(HttpHeaders.CONTENT_TYPE, contentType);
            }
            if (body != null && body.length > 0) {
                spec = spec.body(body);
            }

            return spec.retrieve().toEntity(byte[].class);
        } catch (RestClientResponseException ex) {
            MediaType ct = ex.getResponseHeaders() != null && ex.getResponseHeaders().getContentType() != null
                    ? ex.getResponseHeaders().getContentType()
                    : PROBLEM_JSON;
            return ResponseEntity.status(ex.getStatusCode()).contentType(ct).body(ex.getResponseBodyAsByteArray());
        } catch (Exception ex) {
            return problem(HttpStatus.BAD_GATEWAY, "Сервис недоступен",
                    "Не удалось связаться с нижестоящим сервисом: " + ex.getMessage(), path);
        }
    }

    private String resolveTarget(String path) {
        if (path.startsWith("/api/v1/catalog")) return catalogUrl;
        if (path.startsWith("/api/v1/pets")) return patientUrl;
        if (path.startsWith("/api/v1/appointments")) return appointmentUrl;
        if (path.startsWith("/api/v1/invoices") || path.startsWith("/api/v1/payments")) return billingUrl;
        if (path.startsWith("/api/v1/notifications")) return notificationUrl;
        return null;
    }

    private ResponseEntity<byte[]> problem(HttpStatus status, String title, String detail, String instance) {
        String safeDetail = detail != null ? detail.replace("\"", "'") : "";
        String json = String.format(
                "{\"type\":\"https://vetclinic.ru/errors/gateway\",\"title\":\"%s\",\"status\":%d,\"detail\":\"%s\",\"instance\":\"%s\",\"traceId\":\"%s\"}",
                title, status.value(), safeDetail, instance, UUID.randomUUID());
        return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(json.getBytes(StandardCharsets.UTF_8));
    }
}
