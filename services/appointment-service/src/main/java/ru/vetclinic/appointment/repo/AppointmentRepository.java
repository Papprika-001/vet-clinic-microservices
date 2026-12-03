package ru.vetclinic.appointment.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.appointment.model.Appointment;

import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, String> {
    Optional<Appointment> findByIdempotencyKey(String idempotencyKey);
    List<Appointment> findByOwnerId(String ownerId);
}
