package ru.vetclinic.patient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import ru.vetclinic.patient.error.ApiException;
import ru.vetclinic.patient.model.MedicalRecord;
import ru.vetclinic.patient.model.Pet;
import ru.vetclinic.patient.model.ProcessedEvent;
import ru.vetclinic.patient.repo.MedicalRecordRepository;
import ru.vetclinic.patient.repo.PetRepository;
import ru.vetclinic.patient.repo.ProcessedEventRepository;

import java.time.Instant;
import java.util.*;

@RestController
public class PatientController {

    private static final Logger log = LoggerFactory.getLogger(PatientController.class);
    private static final String DEFAULT_OWNER = "a1b2c3d4-1111-2222-3333-444455556666";

    private final PetRepository petRepo;
    private final MedicalRecordRepository recordRepo;
    private final ProcessedEventRepository processedEventRepo;
    private final RestClient restClient;
    private final String catalogUrl;
    private final String brokerUrl;

    public PatientController(
            PetRepository petRepo,
            MedicalRecordRepository recordRepo,
            ProcessedEventRepository processedEventRepo,
            @Value("${services.catalog-url}") String catalogUrl,
            @Value("${services.broker-url}") String brokerUrl) {
        this.petRepo = petRepo;
        this.recordRepo = recordRepo;
        this.processedEventRepo = processedEventRepo;
        this.restClient = RestClient.create();
        this.catalogUrl = catalogUrl;
        this.brokerUrl = brokerUrl;
    }

    @GetMapping("/api/v1/pets")
    public Map<String, Object> listPets(
            @RequestHeader(value = "X-User-Id", required = false) String ownerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String effectiveOwner = (ownerId == null || ownerId.isBlank()) ? DEFAULT_OWNER : ownerId;
        List<Pet> pets = petRepo.findByOwnerId(effectiveOwner);
        return toPage(pets, page, size);
    }

    @PostMapping("/api/v1/pets")
    public ResponseEntity<Pet> createPet(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-User-Id", required = false) String ownerId,
            @RequestBody Map<String, Object> body) {
        Optional<Pet> existing = petRepo.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(existing.get());
        }
        String name = (String) body.get("name");
        String species = (String) body.get("species");
        if (name == null || name.isBlank() || species == null || species.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/validation",
                    "Ошибка валидации", "Поля name и species обязательны");
        }
        String effectiveOwner = (ownerId == null || ownerId.isBlank()) ? DEFAULT_OWNER : ownerId;
        Double weight = body.get("weightKg") instanceof Number n ? n.doubleValue() : null;
        Pet saved = petRepo.save(new Pet(
                UUID.randomUUID().toString(), effectiveOwner, name, species,
                (String) body.get("breed"), (String) body.get("birthDate"),
                weight, (String) body.get("microchipNumber"), idempotencyKey));
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping("/api/v1/pets/{petId}/medical-records")
    public Map<String, Object> listMedicalRecords(
            @PathVariable String petId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        petRepo.findById(petId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Питомец не найден", "Питомец с ID " + petId + " не найден"));
        return toPage(recordRepo.findByPetId(petId), page, size);
    }

    @PostMapping("/api/v1/pets/{petId}/medical-records")
    public ResponseEntity<MedicalRecord> createMedicalRecord(
            @PathVariable String petId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-User-Role", defaultValue = "VET") String role,
            @RequestBody Map<String, Object> body) {
        if (!"VET".equalsIgnoreCase(role) && !"ADMIN".equalsIgnoreCase(role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "https://vetclinic.ru/errors/forbidden",
                    "Недостаточно прав", "Добавлять медзаписи может только ветеринарный врач (VET)");
        }
        Optional<MedicalRecord> existing = recordRepo.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(existing.get());
        }
        Pet pet = petRepo.findById(petId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Питомец не найден", "Питомец с ID " + petId + " не найден"));

        String appointmentId = (String) body.get("appointmentId");
        String vetId = (String) body.get("vetId");
        String diagnosis = (String) body.get("diagnosis");
        String prescription = (String) body.getOrDefault("prescription", "");
        if (appointmentId == null || vetId == null || diagnosis == null || diagnosis.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "https://vetclinic.ru/errors/validation",
                    "Ошибка валидации", "Поля appointmentId, vetId и diagnosis обязательны");
        }

        // Синхронный вызов clinic-catalog-service для получения ФИО врача
        String vetFullName = resolveVetName(vetId);
        MedicalRecord saved = recordRepo.save(new MedicalRecord(
                UUID.randomUUID().toString(), petId, appointmentId, vetId, vetFullName,
                diagnosis, prescription, Instant.now().toString(), idempotencyKey));

        // Асинхронная публикация события medical.record.created
        publishMedicalRecordCreated(saved, pet.getOwnerId());
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping("/internal/v1/pets/{petId}/verify")
    public Map<String, Object> verifyPetInternal(@PathVariable String petId, @RequestParam String ownerId) {
        Pet pet = petRepo.findById(petId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Питомец не найден", "Питомец с ID " + petId + " не найден"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("exists", true);
        res.put("belongsToOwner", ownerId.equals(pet.getOwnerId()));
        res.put("petName", pet.getName());
        res.put("species", pet.getSpecies());
        return res;
    }

    @PostMapping("/internal/events/appointments")
    public ResponseEntity<Void> onAppointmentEvent(@RequestBody Map<String, Object> envelope) {
        String eventId = String.valueOf(envelope.get("eventId"));
        String eventType = String.valueOf(envelope.get("eventType"));
        if (processedEventRepo.existsById(eventId)) {
            log.info("Duplicate event ignored in patient-service: {}", eventId);
            return ResponseEntity.ok().build();
        }
        processedEventRepo.save(new ProcessedEvent(eventId, Instant.now().toString()));
        if ("appointment.confirmed".equals(eventType)) {
            log.info("Received appointment.confirmed [eventId={}]: prepared visit draft for payload={}",
                    eventId, envelope.get("payload"));
        }
        return ResponseEntity.ok().build();
    }

    @SuppressWarnings("unchecked")
    private String resolveVetName(String vetId) {
        try {
            Map<String, Object> vet = restClient.get()
                    .uri(catalogUrl + "/internal/v1/catalog/veterinarians/{vetId}", vetId)
                    .retrieve()
                    .body(Map.class);
            if (vet != null && vet.get("fullName") != null) {
                return vet.get("fullName").toString();
            }
        } catch (Exception ex) {
            log.warn("Could not fetch vet name from clinic-catalog-service: {}", ex.getMessage());
        }
        return "Ветеринар #" + vetId;
    }

    private void publishMedicalRecordCreated(MedicalRecord record, String ownerId) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", UUID.randomUUID().toString());
            envelope.put("eventType", "medical.record.created");
            envelope.put("schemaVersion", 1);
            envelope.put("occurredAt", Instant.now().toString());
            envelope.put("correlationId", record.getAppointmentId());
            envelope.put("payload", Map.of(
                    "recordId", record.getId(),
                    "petId", record.getPetId(),
                    "ownerId", ownerId,
                    "appointmentId", record.getAppointmentId(),
                    "summary", record.getDiagnosis()
            ));
            restClient.post()
                    .uri(brokerUrl + "/topics/vet.medical/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(envelope)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to publish medical.record.created: {}", ex.getMessage());
        }
    }

    private <T> Map<String, Object> toPage(List<T> all, int page, int size) {
        int from = Math.min(page * size, all.size());
        int to = Math.min(from + size, all.size());
        int totalPages = all.isEmpty() ? 0 : (int) Math.ceil((double) all.size() / size);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", all.subList(from, to));
        res.put("page", page);
        res.put("size", size);
        res.put("totalElements", all.size());
        res.put("totalPages", totalPages);
        return res;
    }
}
