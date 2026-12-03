package ru.vetclinic.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import ru.vetclinic.billing.error.ApiException;
import ru.vetclinic.billing.model.Invoice;
import ru.vetclinic.billing.model.ProcessedEvent;
import ru.vetclinic.billing.repo.InvoiceRepository;
import ru.vetclinic.billing.repo.ProcessedEventRepository;

import java.time.Instant;
import java.util.*;

@RestController
public class BillingController {

    private static final Logger log = LoggerFactory.getLogger(BillingController.class);
    private static final String DEFAULT_OWNER = "a1b2c3d4-1111-2222-3333-444455556666";

    private final InvoiceRepository invoiceRepo;
    private final ProcessedEventRepository processedEventRepo;
    private final RestClient restClient = RestClient.create();
    private final String brokerUrl;

    public BillingController(
            InvoiceRepository invoiceRepo,
            ProcessedEventRepository processedEventRepo,
            @Value("${services.broker-url}") String brokerUrl) {
        this.invoiceRepo = invoiceRepo;
        this.processedEventRepo = processedEventRepo;
        this.brokerUrl = brokerUrl;
    }

    @GetMapping("/api/v1/invoices")
    public Map<String, Object> listInvoices(
            @RequestHeader(value = "X-User-Id", required = false) String ownerId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String effectiveOwner = (ownerId == null || ownerId.isBlank()) ? DEFAULT_OWNER : ownerId;
        List<Invoice> filtered = invoiceRepo.findByOwnerId(effectiveOwner).stream()
                .filter(i -> status == null || status.equalsIgnoreCase(i.getStatus()))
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

    @GetMapping("/api/v1/invoices/{invoiceId}")
    public Invoice getInvoice(@PathVariable String invoiceId) {
        return invoiceRepo.findById(invoiceId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Счёт не найден", "Счёт с ID " + invoiceId + " не найден"));
    }

    @PostMapping("/internal/v1/payments")
    public ResponseEntity<Map<String, Object>> createPrepaymentInternal(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody Map<String, Object> body) {
        Optional<Invoice> existing = invoiceRepo.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(toPaymentResp(existing.get()));
        }

        String appointmentId = (String) body.get("appointmentId");
        String ownerId = (String) body.get("ownerId");
        if (appointmentId == null || ownerId == null || !(body.get("amount") instanceof Number amountNum)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/validation",
                    "Некорректный запрос", "Поля appointmentId, ownerId и amount обязательны");
        }

        String invoiceId = UUID.randomUUID().toString();
        String paymentId = UUID.randomUUID().toString();
        String currency = String.valueOf(body.getOrDefault("currency", "RUB"));
        String paymentUrl = "https://pay.vetclinic.ru/pay/" + paymentId;

        Invoice saved = invoiceRepo.save(new Invoice(
                invoiceId, paymentId, appointmentId, ownerId, amountNum.doubleValue(),
                currency, "PENDING", paymentUrl, Instant.now().toString(), idempotencyKey));
        log.info("Created prepayment invoice={} paymentId={} for appointment={}", invoiceId, paymentId, appointmentId);
        return ResponseEntity.status(HttpStatus.CREATED).body(toPaymentResp(saved));
    }

    @PostMapping("/api/v1/payments/webhook")
    public Map<String, Object> handlePaymentWebhook(@RequestBody Map<String, Object> body) {
        String paymentId = (String) body.get("paymentId");
        String status = (String) body.get("status");
        String signature = (String) body.get("signature");
        if (signature == null || !signature.startsWith("sha256=")) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "https://vetclinic.ru/errors/invalid-signature",
                    "Неверная подпись вебхука", "Поле signature должно начинаться с sha256=");
        }
        Invoice invoice = invoiceRepo.findByPaymentId(paymentId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Платёж не найден", "Платёж " + paymentId + " не найден"));

        if ("SUCCEEDED".equalsIgnoreCase(status)) {
            invoice.setStatus("PAID");
            invoiceRepo.save(invoice);
            publishEvent("vet.payments", "payment.completed", invoice.getAppointmentId(), Map.of(
                    "paymentId", invoice.getPaymentId(),
                    "appointmentId", invoice.getAppointmentId(),
                    "amount", invoice.getAmount(),
                    "currency", invoice.getCurrency()
            ));
        } else if ("FAILED".equalsIgnoreCase(status)) {
            invoice.setStatus("FAILED");
            invoiceRepo.save(invoice);
            publishEvent("vet.payments", "payment.failed", invoice.getAppointmentId(), Map.of(
                    "paymentId", invoice.getPaymentId(),
                    "appointmentId", invoice.getAppointmentId(),
                    "reason", String.valueOf(body.getOrDefault("reason", "PAYMENT_DECLINED"))
            ));
        } else {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/bad-status",
                    "Неизвестный статус", "Допустимые статусы: SUCCEEDED или FAILED");
        }
        return Map.of("received", true);
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/internal/events/commands")
    public ResponseEntity<Void> onBillingCommand(@RequestBody Map<String, Object> envelope) {
        String eventId = String.valueOf(envelope.get("eventId"));
        String eventType = String.valueOf(envelope.get("eventType"));
        if (processedEventRepo.existsById(eventId)) {
            return ResponseEntity.ok().build();
        }
        processedEventRepo.save(new ProcessedEvent(eventId, Instant.now().toString()));

        if ("billing.refund.requested".equals(eventType)) {
            Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
            String paymentId = String.valueOf(payload.get("paymentId"));
            invoiceRepo.findByPaymentId(paymentId).ifPresent(inv -> {
                inv.setStatus("REFUNDED");
                invoiceRepo.save(inv);
                log.info("Executed refund for paymentId={} appointment={}", paymentId, inv.getAppointmentId());
                publishEvent("vet.payments", "payment.refunded", inv.getAppointmentId(), Map.of(
                        "refundId", UUID.randomUUID().toString(),
                        "paymentId", inv.getPaymentId(),
                        "appointmentId", inv.getAppointmentId(),
                        "amount", inv.getAmount(),
                        "currency", inv.getCurrency()
                ));
            });
        }
        return ResponseEntity.ok().build();
    }

    private Map<String, Object> toPaymentResp(Invoice inv) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("paymentId", inv.getPaymentId());
        res.put("invoiceId", inv.getId());
        res.put("status", inv.getStatus());
        res.put("paymentUrl", inv.getPaymentUrl());
        return res;
    }

    private void publishEvent(String topic, String eventType, String correlationId, Map<String, Object> payload) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", UUID.randomUUID().toString());
            envelope.put("eventType", eventType);
            envelope.put("schemaVersion", 1);
            envelope.put("occurredAt", Instant.now().toString());
            envelope.put("correlationId", correlationId);
            envelope.put("payload", payload);
            restClient.post()
                    .uri(brokerUrl + "/topics/{topic}/events", topic)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(envelope)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Event broker unavailable for [{}]: {}", topic, ex.getMessage());
        }
    }
}
