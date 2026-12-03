package ru.vetclinic.patient.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.patient.model.MedicalRecord;
import java.util.List;
import java.util.Optional;

public interface MedicalRecordRepository extends JpaRepository<MedicalRecord, String> {
    List<MedicalRecord> findByPetId(String petId);
    Optional<MedicalRecord> findByIdempotencyKey(String idempotencyKey);
}
