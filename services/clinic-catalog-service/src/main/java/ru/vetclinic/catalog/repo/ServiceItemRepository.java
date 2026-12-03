package ru.vetclinic.catalog.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.catalog.model.ServiceItem;

public interface ServiceItemRepository extends JpaRepository<ServiceItem, String> {
}
