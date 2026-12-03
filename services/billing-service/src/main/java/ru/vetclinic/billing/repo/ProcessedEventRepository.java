package ru.vetclinic.billing.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.billing.model.ProcessedEvent;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, String> {
}
