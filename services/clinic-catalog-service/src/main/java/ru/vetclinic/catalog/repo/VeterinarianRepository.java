package ru.vetclinic.catalog.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.catalog.model.Veterinarian;

public interface VeterinarianRepository extends JpaRepository<Veterinarian, String> {
}
