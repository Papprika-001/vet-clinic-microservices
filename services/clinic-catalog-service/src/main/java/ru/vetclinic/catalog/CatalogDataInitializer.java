package ru.vetclinic.catalog;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.vetclinic.catalog.model.ServiceItem;
import ru.vetclinic.catalog.model.Veterinarian;
import ru.vetclinic.catalog.repo.ServiceItemRepository;
import ru.vetclinic.catalog.repo.VeterinarianRepository;

@Configuration
public class CatalogDataInitializer {

    @Bean
    CommandLineRunner seedCatalog(ServiceItemRepository services, VeterinarianRepository vets) {
        return args -> {
            String branchId = "11111111-2222-3333-4444-555555555555";
            if (services.count() == 0) {
                services.save(new ServiceItem(
                        "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                        "Первичный приём терапевта",
                        "CONSULTATION", 30, 2500.0, "RUB", true, branchId));
                services.save(new ServiceItem(
                        "8d0f7780-8536-41ef-a55c-f18ad2a01bf8",
                        "Комплексная вакцинация",
                        "VACCINATION", 20, 1800.0, "RUB", true, branchId));
            }
            if (vets.count() == 0) {
                vets.save(new Veterinarian(
                        "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                        "Смирнова Елена Викторовна", "THERAPIST", branchId, 9));
                vets.save(new Veterinarian(
                        "4eb96a75-6828-4673-c4ad-3d074a77bfb7",
                        "Ковалёв Андрей Сергеевич", "SURGEON", branchId, 12));
            }
        };
    }
}
