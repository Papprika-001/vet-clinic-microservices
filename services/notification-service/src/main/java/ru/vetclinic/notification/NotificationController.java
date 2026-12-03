package ru.vetclinic.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.vetclinic.notification.error.ApiException;
import ru.vetclinic.notification.model.NotificationRecord;
import ru.vetclinic.notification.repo.NotificationRepository;

import java.time.Instant;
import java.util.*;

@RestController
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);
    private static final String DEFAULT_OWNER = "a1b2c3d4-1111-2222-3333-444455556666";

    private final NotificationRepository repo;

    public NotificationController(NotificationRepository repo) {
        this.repo = repo;
    }

    @GetMapping("/api/v1/notifications")
    public Map<String, Object> listNotifications(
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(required = false) String channel,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String recipient = (userId == null || userId.isBlank()) ? DEFAULT_OWNER : userId;
        List<NotificationRecord> filtered = repo.findByRecipientId(recipient).stream()
                .filter(n -> channel == null || channel.equalsIgnoreCase(n.getChannel()))
                .toList();
        int from = Math.min(page * size, filtered.size());
        int to = Math.min(from + size, filtered.size());
        int totalPages = filtered.isEmpty() ? 0 : (int) Math.ceil((double) filtered.size() / size);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", filtered.subList(from, to));
        res.put("page", page);
        res.put("size", size);
        res.put("totalElements", filtered.size());
        res.put("totalPages", totalPages);
        return res;
    }

    @PostMapping("/internal/v1/notifications/send")
    public ResponseEntity<NotificationRecord> sendManual(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody Map<String, Object> body) {
        Optional<NotificationRecord> existing = repo.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(existing.get());
        }
        String recipientId = (String) body.get("recipientId");
        String channel = (String) body.get("channel");
        String templateCode = (String) body.get("templateCode");
        if (recipientId == null || channel == null || templateCode == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/validation",
                    "Некорректный запрос", "Поля recipientId, channel и templateCode обязательны");
        }
        NotificationRecord saved = repo.save(new NotificationRecord(
                UUID.randomUUID().toString(), recipientId, channel, templateCode,
                "DELIVERED", Instant.now().toString(), idempotencyKey));
        log.info("[MOCK SMS/EMAIL] Sent {} ({}) to {}", templateCode, channel, recipientId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(saved);
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/internal/events")
    public ResponseEntity<Void> onEvent(@RequestBody Map<String, Object> envelope) {
        String eventId = String.valueOf(envelope.get("eventId"));
        String eventType = String.valueOf(envelope.get("eventType"));
        if (repo.findByIdempotencyKey(eventId).isPresent()) {
            return ResponseEntity.ok().build();
        }
        Map<String, Object> payload = (Map<String, Object>) envelope.getOrDefault("payload", Map.of());
        String recipientId = String.valueOf(payload.getOrDefault("ownerId", DEFAULT_OWNER));
        String templateCode = switch (eventType) {
            case "appointment.confirmed" -> "APPOINTMENT_CONFIRMED";
            case "appointment.cancelled" -> "APPOINTMENT_CANCELLED";
            case "appointment.expired" -> "APPOINTMENT_EXPIRED";
            case "payment.refunded" -> "PAYMENT_REFUNDED";
            case "medical.record.created" -> "MEDICAL_RECORD_READY";
            default -> null;
        };
        if (templateCode != null) {
            repo.save(new NotificationRecord(
                    UUID.randomUUID().toString(), recipientId, "SMS", templateCode,
                    "DELIVERED", Instant.now().toString(), eventId));
            log.info("[MOCK SMS] Delivered {} to owner={} for eventId={}", templateCode, recipientId, eventId);
        }
        return ResponseEntity.ok().build();
    }
}
