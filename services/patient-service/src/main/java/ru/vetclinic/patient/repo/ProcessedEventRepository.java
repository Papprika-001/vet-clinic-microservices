package ru.vetclinic.patient.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.patient.model.ProcessedEvent;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, String> {
}
