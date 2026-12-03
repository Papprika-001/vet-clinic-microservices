package ru.vetclinic.appointment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import ru.vetclinic.appointment.client.DownstreamClients;
import ru.vetclinic.appointment.error.ApiException;
import ru.vetclinic.appointment.model.Appointment;
import ru.vetclinic.appointment.model.ProcessedEvent;
import ru.vetclinic.appointment.repo.AppointmentRepository;
import ru.vetclinic.appointment.repo.ProcessedEventRepository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AppointmentSagaService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentSagaService.class);

    private final AppointmentRepository appointmentRepo;
    private final ProcessedEventRepository processedEventRepo;
    private final DownstreamClients clients;

    // In-memory блокировка слотов (имитация Redis SET NX EX 900)
    private final Map<String, String> slotLocks = new ConcurrentHashMap<>();

    public AppointmentSagaService(
            AppointmentRepository appointmentRepo,
            ProcessedEventRepository processedEventRepo,
            DownstreamClients clients) {
        this.appointmentRepo = appointmentRepo;
        this.processedEventRepo = processedEventRepo;
        this.clients = clients;
    }

    public Appointment createAppointment(String idempotencyKey, String ownerId, Map<String, Object> req) {
        // 1. Проверка идемпотентности
        Optional<Appointment> existing = appointmentRepo.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("Idempotent replay for key={}, returning appointment={}", idempotencyKey, existing.get().getId());
            return existing.get();
        }

        String petId = (String) req.get("petId");
        String vetId = (String) req.get("vetId");
        String serviceId = (String) req.get("serviceId");
        String slotStart = (String) req.get("slotStart");
        if (petId == null || vetId == null || serviceId == null || slotStart == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/validation",
                    "Некорректные данные", "Поля petId, vetId, serviceId и slotStart обязательны");
        }

        // 2. Синхронная проверка питомца (patient-service)
        Map<String, Object> petCheck;
        try {
            petCheck = clients.verifyPet(petId, ownerId);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/pet-not-found",
                    "Питомец не найден", "Питомец с ID " + petId + " не найден в patient-service");
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "https://vetclinic.ru/errors/patient-unavailable",
                    "Сервис пациентов недоступен", "Не удалось проверить питомца: " + ex.getMessage());
        }
        if (petCheck == null || !Boolean.TRUE.equals(petCheck.get("belongsToOwner"))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "https://vetclinic.ru/errors/pet-ownership",
                    "Доступ запрещён", "Питомец не принадлежит текущему владельцу");
        }

        // 3. Синхронная проверка врача и расчёт цены (clinic-catalog-service)
        Map<String, Object> slotCheck;
        try {
            slotCheck = clients.validateSlot(vetId, serviceId, slotStart);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/catalog-not-found",
                    "Врач или услуга не найдены", "Проверьте vetId и serviceId в clinic-catalog-service");
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "https://vetclinic.ru/errors/catalog-unavailable",
                    "Сервис каталога недоступен", "Не удалось проверить расписание: " + ex.getMessage());
        }
        double price = ((Number) slotCheck.get("price")).doubleValue();
        String currency = String.valueOf(slotCheck.getOrDefault("currency", "RUB"));
        int durationMinutes = ((Number) slotCheck.getOrDefault("durationMinutes", 30)).intValue();

        // 4. Атомарное удержание слота (защита от двойного бронирования)
        String lockKey = slotKey(vetId, slotStart);
        String appointmentId = UUID.randomUUID().toString();
        if (slotLocks.putIfAbsent(lockKey, appointmentId) != null) {
            throw new ApiException(HttpStatus.CONFLICT, "https://vetclinic.ru/errors/slot-conflict",
                    "Слот уже занят", "Слот " + slotStart + " у выбранного ветеринара уже забронирован");
        }

        String slotEnd = calculateEndTime(slotStart, durationMinutes);
        String expiresAt = Instant.now().plus(15, ChronoUnit.MINUTES).toString();
        Appointment appt = new Appointment(
                appointmentId, ownerId, petId, vetId, serviceId,
                slotStart, slotEnd, "PENDING_PAYMENT", price, currency,
                null, null, expiresAt, idempotencyKey);
        appointmentRepo.save(appt);

        // 5. Синхронный вызов billing-service для создания предоплаты
        try {
            Map<String, Object> paymentReq = Map.of(
                    "appointmentId", appointmentId,
                    "ownerId", ownerId,
                    "amount", price,
                    "currency", currency,
                    "description", "Предоплата записи #" + appointmentId
            );
            Map<String, Object> paymentResp = clients.createPrepayment(idempotencyKey, paymentReq);
            appt.setPaymentId(String.valueOf(paymentResp.get("paymentId")));
            appt.setPaymentUrl(String.valueOf(paymentResp.get("paymentUrl")));
            return appointmentRepo.save(appt);
        } catch (Exception ex) {
            // КОМПЕНСАЦИЯ САГИ при недоступности/сбое billing-service
            log.warn("Saga compensation: billing-service failed for appointment={}, releasing slot lock", appointmentId);
            appt.setStatus("CANCELLED");
            appointmentRepo.save(appt);
            slotLocks.remove(lockKey, appointmentId);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "https://vetclinic.ru/errors/billing-unavailable",
                    "Платёжный сервис недоступен",
                    "Не удалось создать предоплату; бронь отменена, слот автоматически освобождён.");
        }
    }

    public Appointment cancelAppointment(String appointmentId, String reason) {
        Appointment appt = appointmentRepo.findById(appointmentId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Запись не найдена", "Запись " + appointmentId + " не найдена"));

        if ("COMPLETED".equals(appt.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "https://vetclinic.ru/errors/already-completed",
                    "Отмена невозможна", "Нельзя отменить уже завершённый визит");
        }

        boolean wasConfirmed = "CONFIRMED".equals(appt.getStatus());
        appt.setStatus("CANCELLED");
        appointmentRepo.save(appt);
        slotLocks.remove(slotKey(appt.getVetId(), appt.getSlotStart()));

        publish("vet.appointments", "appointment.cancelled", appt.getId(), Map.of(
                "appointmentId", appt.getId(),
                "ownerId", appt.getOwnerId(),
                "reason", reason != null ? reason : "USER_CANCELLED"
        ));

        if (wasConfirmed && appt.getPaymentId() != null) {
            publish("vet.billing.commands", "billing.refund.requested", appt.getId(), Map.of(
                    "appointmentId", appt.getId(),
                    "paymentId", appt.getPaymentId(),
                    "reason", "USER_CANCELLED"
            ));
        }
        return appt;
    }

    public Appointment expireAppointment(String appointmentId) {
        Appointment appt = appointmentRepo.findById(appointmentId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Запись не найдена", "Запись " + appointmentId + " не найдена"));
        if ("PENDING_PAYMENT".equals(appt.getStatus())) {
            appt.setStatus("EXPIRED");
            appointmentRepo.save(appt);
            slotLocks.remove(slotKey(appt.getVetId(), appt.getSlotStart()));
            publish("vet.appointments", "appointment.expired", appt.getId(), Map.of(
                    "appointmentId", appt.getId(),
                    "ownerId", appt.getOwnerId()
            ));
        }
        return appt;
    }

    @SuppressWarnings("unchecked")
    public void handlePaymentEvent(Map<String, Object> envelope) {
        String eventId = String.valueOf(envelope.get("eventId"));
        String eventType = String.valueOf(envelope.get("eventType"));
        if (processedEventRepo.existsById(eventId)) {
            log.info("Duplicate Kafka event ignored (idempotent): eventId={}", eventId);
            return;
        }
        processedEventRepo.save(new ProcessedEvent(eventId, Instant.now().toString()));

        Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        if (payload == null) return;
        String appointmentId = String.valueOf(payload.get("appointmentId"));
        String paymentId = String.valueOf(payload.get("paymentId"));

        Optional<Appointment> opt = appointmentRepo.findById(appointmentId);
        if (opt.isEmpty()) return;
        Appointment appt = opt.get();

        if ("payment.completed".equals(eventType)) {
            if ("PENDING_PAYMENT".equals(appt.getStatus())) {
                appt.setStatus("CONFIRMED");
                appointmentRepo.save(appt);
                publish("vet.appointments", "appointment.confirmed", appt.getId(), Map.of(
                        "appointmentId", appt.getId(),
                        "ownerId", appt.getOwnerId(),
                        "petId", appt.getPetId(),
                        "vetId", appt.getVetId(),
                        "slotStart", appt.getSlotStart()
                ));
                log.info("Appointment CONFIRMED: {}", appt.getId());
            } else if ("EXPIRED".equals(appt.getStatus()) || "CANCELLED".equals(appt.getStatus())) {
                // КОМПЕНСАЦИЯ САГИ: поздняя оплата после истечения 15 минут → автоматический возврат
                log.warn("Late payment for {} appointment={}: requesting refund for payment={}",
                        appt.getStatus(), appt.getId(), paymentId);
                publish("vet.billing.commands", "billing.refund.requested", appt.getId(), Map.of(
                        "appointmentId", appt.getId(),
                        "paymentId", paymentId,
                        "reason", "LATE_PAYMENT_AFTER_EXPIRY"
                ));
            }
        } else if ("payment.failed".equals(eventType)) {
            // КОМПЕНСАЦИЯ САГИ: оплата отклонена → отменяем запись и освобождаем слот
            appt.setStatus("CANCELLED");
            appointmentRepo.save(appt);
            slotLocks.remove(slotKey(appt.getVetId(), appt.getSlotStart()));
            publish("vet.appointments", "appointment.cancelled", appt.getId(), Map.of(
                    "appointmentId", appt.getId(),
                    "ownerId", appt.getOwnerId(),
                    "reason", "PAYMENT_FAILED"
            ));
            log.info("Saga compensation: payment.failed -> appointment={} CANCELLED and slot freed", appt.getId());
        }
    }

    public boolean isSlotLocked(String vetId, String slotStart) {
        return slotLocks.containsKey(slotKey(vetId, slotStart));
    }

    private String slotKey(String vetId, String slotStart) {
        return vetId + "::" + slotStart;
    }

    private String calculateEndTime(String slotStart, int durationMinutes) {
        try {
            return Instant.parse(slotStart).plus(durationMinutes, ChronoUnit.MINUTES).toString();
        } catch (Exception ex) {
            return slotStart;
        }
    }

    private void publish(String topic, String eventType, String correlationId, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.randomUUID().toString());
        envelope.put("eventType", eventType);
        envelope.put("schemaVersion", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("correlationId", correlationId);
        envelope.put("payload", payload);
        clients.publishEvent(topic, envelope);
    }
}
