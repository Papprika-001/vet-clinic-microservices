package ru.vetclinic.patient.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.patient.model.Pet;
import java.util.List;
import java.util.Optional;

public interface PetRepository extends JpaRepository<Pet, String> {
    List<Pet> findByOwnerId(String ownerId);
    Optional<Pet> findByIdempotencyKey(String idempotencyKey);
}
