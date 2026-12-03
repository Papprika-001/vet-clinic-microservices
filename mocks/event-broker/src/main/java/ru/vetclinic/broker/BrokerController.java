package ru.vetclinic.broker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

@RestController
public class BrokerController {

    private static final Logger log = LoggerFactory.getLogger(BrokerController.class);
    private final RestClient restClient = RestClient.create();
    private final List<Map<String, Object>> eventLog = new CopyOnWriteArrayList<>();

    private final Map<String, List<String>> topicSubscribers;

    public BrokerController(
            @Value("${APPOINTMENT_EVENTS_URL:http://localhost:8083/internal/events/payments}") String apptUrl,
            @Value("${NOTIFICATION_EVENTS_URL:http://localhost:8085/internal/events}") String notifUrl,
            @Value("${PATIENT_EVENTS_URL:http://localhost:8082/internal/events/appointments}") String patientUrl,
            @Value("${BILLING_EVENTS_URL:http://localhost:8084/internal/events/commands}") String billingUrl
    ) {
        this.topicSubscribers = Map.of(
                "vet.payments", List.of(apptUrl, notifUrl),
                "vet.appointments", List.of(notifUrl, patientUrl),
                "vet.billing.commands", List.of(billingUrl),
                "vet.medical", List.of(notifUrl)
        );
    }

    @PostMapping("/topics/{topic}/events")
    public ResponseEntity<Map<String, Object>> publish(
            @PathVariable String topic,
            @RequestBody Map<String, Object> envelope) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("topic", topic);
        record.put("receivedAt", Instant.now().toString());
        record.put("envelope", envelope);
        eventLog.add(record);

        log.info("Published to topic [{}]: eventType={} eventId={}",
                topic, envelope.get("eventType"), envelope.get("eventId"));

        List<String> targets = topicSubscribers.getOrDefault(topic, List.of());
        for (String targetUrl : targets) {
            CompletableFuture.runAsync(() -> deliver(topic, targetUrl, envelope));
        }

        return ResponseEntity.accepted().body(Map.of(
                "status", "ACCEPTED",
                "topic", topic,
                "subscribersNotified", targets.size()
        ));
    }

    private void deliver(String topic, String targetUrl, Map<String, Object> envelope) {
        try {
            restClient.post()
                    .uri(targetUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(envelope)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Delivered [{}] -> {}", topic, targetUrl);
        } catch (Exception ex) {
            log.warn("Failed to deliver [{}] -> {}: {}", topic, targetUrl, ex.getMessage());
        }
    }

    @GetMapping("/events")
    public List<Map<String, Object>> listEvents(@RequestParam(required = false) String topic) {
        if (topic == null || topic.isBlank()) {
            return eventLog;
        }
        return eventLog.stream()
                .filter(e -> topic.equals(e.get("topic")))
                .toList();
    }

    @DeleteMapping("/events")
    public ResponseEntity<Void> clearEvents() {
        eventLog.clear();
        return ResponseEntity.noContent().build();
    }
}
