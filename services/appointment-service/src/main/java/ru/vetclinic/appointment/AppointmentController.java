package ru.vetclinic.appointment;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.vetclinic.appointment.error.ApiException;
import ru.vetclinic.appointment.model.Appointment;
import ru.vetclinic.appointment.repo.AppointmentRepository;
import ru.vetclinic.appointment.service.AppointmentSagaService;

import java.util.*;

@RestController
public class AppointmentController {

    private static final String DEFAULT_OWNER = "a1b2c3d4-1111-2222-3333-444455556666";

    private final AppointmentSagaService sagaService;
    private final AppointmentRepository appointmentRepo;

    public AppointmentController(AppointmentSagaService sagaService, AppointmentRepository appointmentRepo) {
        this.sagaService = sagaService;
        this.appointmentRepo = appointmentRepo;
    }

    @GetMapping("/api/v1/appointments")
    public Map<String, Object> listAppointments(
            @RequestHeader(value = "X-User-Id", required = false) String ownerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String petId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String effectiveOwner = (ownerId == null || ownerId.isBlank()) ? DEFAULT_OWNER : ownerId;
        List<Appointment> filtered = appointmentRepo.findByOwnerId(effectiveOwner).stream()
                .filter(a -> status == null || status.equalsIgnoreCase(a.getStatus()))
                .filter(a -> petId == null || petId.equals(a.getPetId()))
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

    @PostMapping("/api/v1/appointments")
    public ResponseEntity<Appointment> createAppointment(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-User-Id", required = false) String ownerId,
            @RequestBody Map<String, Object> body) {
        String effectiveOwner = (ownerId == null || ownerId.isBlank()) ? DEFAULT_OWNER : ownerId;
        Appointment created = sagaService.createAppointment(idempotencyKey, effectiveOwner, body);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/api/v1/appointments/{appointmentId}")
    public Appointment getAppointment(@PathVariable String appointmentId) {
        return appointmentRepo.findById(appointmentId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Запись не найдена", "Запись с ID " + appointmentId + " не найдена"));
    }

    @PostMapping("/api/v1/appointments/{appointmentId}/cancel")
    public Appointment cancelAppointment(
            @PathVariable String appointmentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) Map<String, Object> body) {
        String reason = body != null && body.get("reason") != null ? body.get("reason").toString() : "USER_CANCELLED";
        return sagaService.cancelAppointment(appointmentId, reason);
    }

    @GetMapping("/internal/v1/appointments/{appointmentId}")
    public Appointment getAppointmentInternal(@PathVariable String appointmentId) {
        return getAppointment(appointmentId);
    }

    @PostMapping("/internal/v1/appointments/{appointmentId}/expire")
    public Appointment expireForDemo(@PathVariable String appointmentId) {
        return sagaService.expireAppointment(appointmentId);
    }

    @PostMapping("/internal/events/payments")
    public ResponseEntity<Void> onPaymentEvent(@RequestBody Map<String, Object> envelope) {
        sagaService.handlePaymentEvent(envelope);
        return ResponseEntity.ok().build();
    }
}
