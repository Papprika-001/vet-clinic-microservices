package ru.vetclinic.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import ru.vetclinic.catalog.error.ApiException;
import ru.vetclinic.catalog.model.ServiceItem;
import ru.vetclinic.catalog.model.Veterinarian;
import ru.vetclinic.catalog.repo.ServiceItemRepository;
import ru.vetclinic.catalog.repo.VeterinarianRepository;

import java.util.*;

@RestController
public class CatalogController {

    private static final Logger log = LoggerFactory.getLogger(CatalogController.class);

    private final ServiceItemRepository serviceRepo;
    private final VeterinarianRepository vetRepo;

    public CatalogController(ServiceItemRepository serviceRepo, VeterinarianRepository vetRepo) {
        this.serviceRepo = serviceRepo;
        this.vetRepo = vetRepo;
    }

    @GetMapping("/api/v1/catalog/services")
    public Map<String, Object> listServices(
            @RequestParam(required = false) String branchId,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        List<ServiceItem> filtered = serviceRepo.findAll().stream()
                .filter(s -> branchId == null || branchId.equals(s.getBranchId()))
                .filter(s -> category == null || category.equalsIgnoreCase(s.getCategory()))
                .toList();
        return toPage(filtered, page, size);
    }

    @GetMapping("/api/v1/catalog/veterinarians")
    public Map<String, Object> listVeterinarians(
            @RequestParam(required = false) String branchId,
            @RequestParam(required = false) String specialization,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        List<Veterinarian> filtered = vetRepo.findAll().stream()
                .filter(v -> branchId == null || branchId.equals(v.getBranchId()))
                .filter(v -> specialization == null || specialization.equalsIgnoreCase(v.getSpecialization()))
                .toList();
        return toPage(filtered, page, size);
    }

    @GetMapping("/api/v1/catalog/veterinarians/{vetId}/schedule")
    public Map<String, Object> getVetSchedule(@PathVariable String vetId, @RequestParam String date) {
        vetRepo.findById(vetId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Ресурс не найден", "Ветеринар с ID " + vetId + " не найден"));

        List<Map<String, String>> slots = List.of(
                Map.of("startTime", date + "T10:00:00Z", "endTime", date + "T10:30:00Z"),
                Map.of("startTime", date + "T10:30:00Z", "endTime", date + "T11:00:00Z"),
                Map.of("startTime", date + "T11:00:00Z", "endTime", date + "T11:30:00Z")
        );
        return Map.of("vetId", vetId, "date", date, "slots", slots);
    }

    @GetMapping("/internal/v1/catalog/validate-slot")
    public Map<String, Object> validateSlotInternal(
            @RequestParam String vetId,
            @RequestParam String serviceId,
            @RequestParam String slotStart) {
        vetRepo.findById(vetId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Ресурс не найден", "Ветеринар с ID " + vetId + " не найден"));
        ServiceItem service = serviceRepo.findById(serviceId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Ресурс не найден", "Услуга с ID " + serviceId + " не найдена"));

        log.info("Validated slot vetId={} serviceId={} slotStart={} price={}", vetId, serviceId, slotStart, service.getPrice());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("valid", true);
        res.put("vetId", vetId);
        res.put("serviceId", serviceId);
        res.put("price", service.getPrice());
        res.put("currency", service.getCurrency());
        res.put("durationMinutes", service.getDurationMinutes());
        return res;
    }

    @GetMapping("/internal/v1/catalog/veterinarians/{vetId}")
    public Veterinarian getVeterinarianInternal(@PathVariable String vetId) {
        return vetRepo.findById(vetId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "https://vetclinic.ru/errors/not-found",
                "Ресурс не найден", "Ветеринар с ID " + vetId + " не найден"));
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
