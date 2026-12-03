package ru.vetclinic.appointment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import ru.vetclinic.appointment.client.DownstreamClients;
import ru.vetclinic.appointment.error.ApiException;
import ru.vetclinic.appointment.model.Appointment;
import ru.vetclinic.appointment.repo.AppointmentRepository;
import ru.vetclinic.appointment.repo.ProcessedEventRepository;
import ru.vetclinic.appointment.service.AppointmentSagaService;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class AppointmentSagaServiceTest {

    @Autowired
    private AppointmentSagaService sagaService;

    @Autowired
    private AppointmentRepository appointmentRepo;

    @Autowired
    private ProcessedEventRepository processedEventRepo;

    @MockBean
    private DownstreamClients clients;

    private static final String OWNER = "a1b2c3d4-1111-2222-3333-444455556666";
    private static final String PET = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d";
    private static final String VET = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
    private static final String SERVICE = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

    @BeforeEach
    void setup() {
        appointmentRepo.deleteAll();
        processedEventRepo.deleteAll();
        when(clients.verifyPet(PET, OWNER)).thenReturn(Map.of("exists", true, "belongsToOwner", true));
        when(clients.validateSlot(eq(VET), eq(SERVICE), anyString()))
                .thenReturn(Map.of("valid", true, "price", 2500.0, "currency", "RUB", "durationMinutes", 30));
        when(clients.createPrepayment(anyString(), anyMap()))
                .thenReturn(Map.of("paymentId", "pay-1", "paymentUrl", "https://pay.vetclinic.ru/pay/pay-1"));
    }

    @Test
    void happyPathCreatesAndConfirmsAppointment() {
        String slot = "2026-12-20T10:00:00Z";
        Appointment appt = sagaService.createAppointment("idem-happy-1", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot));

        assertThat(appt.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(sagaService.isSlotLocked(VET, slot)).isTrue();

        sagaService.handlePaymentEvent(Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", "payment.completed",
                "payload", Map.of("appointmentId", appt.getId(), "paymentId", "pay-1")
        ));

        Appointment updated = appointmentRepo.findById(appt.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo("CONFIRMED");
        verify(clients).publishEvent(eq("vet.appointments"), argThat(m -> "appointment.confirmed".equals(m.get("eventType"))));
    }

    @Test
    void paymentFailedCompensatesAndFreesSlot() {
        String slot = "2026-12-20T11:00:00Z";
        Appointment appt = sagaService.createAppointment("idem-fail-1", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot));

        sagaService.handlePaymentEvent(Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", "payment.failed",
                "payload", Map.of("appointmentId", appt.getId(), "paymentId", "pay-1")
        ));

        Appointment updated = appointmentRepo.findById(appt.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo("CANCELLED");
        assertThat(sagaService.isSlotLocked(VET, slot)).isFalse();
        verify(clients).publishEvent(eq("vet.appointments"), argThat(m -> "appointment.cancelled".equals(m.get("eventType"))));
    }

    @Test
    void latePaymentAfterExpiryTriggersRefundCompensation() {
        String slot = "2026-12-20T12:00:00Z";
        Appointment appt = sagaService.createAppointment("idem-late-1", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot));
        sagaService.expireAppointment(appt.getId());

        sagaService.handlePaymentEvent(Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", "payment.completed",
                "payload", Map.of("appointmentId", appt.getId(), "paymentId", "pay-1")
        ));

        verify(clients).publishEvent(eq("vet.billing.commands"), argThat(m -> "billing.refund.requested".equals(m.get("eventType"))));
    }

    @Test
    void billingFailureCompensatesImmediatelyAndReturns503() {
        String slot = "2026-12-20T13:00:00Z";
        when(clients.createPrepayment(anyString(), anyMap())).thenThrow(new RuntimeException("Connection refused"));

        assertThatThrownBy(() -> sagaService.createAppointment("idem-503", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot)))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .hasToString("503 SERVICE_UNAVAILABLE");

        assertThat(sagaService.isSlotLocked(VET, slot)).isFalse();
    }

    @Test
    void idempotencyKeyPreventsDuplicateAppointment() {
        String slot = "2026-12-20T14:00:00Z";
        Appointment first = sagaService.createAppointment("idem-dup-1", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot));
        Appointment second = sagaService.createAppointment("idem-dup-1", OWNER, Map.of(
                "petId", PET, "vetId", VET, "serviceId", SERVICE, "slotStart", slot));

        assertThat(second.getId()).isEqualTo(first.getId());
    }
}
