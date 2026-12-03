package ru.vetclinic.appointment.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.appointment.model.ProcessedEvent;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, String> {
}
