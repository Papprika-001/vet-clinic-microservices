package ru.vetclinic.patient;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.vetclinic.patient.model.Pet;
import ru.vetclinic.patient.repo.PetRepository;

@Configuration
public class PatientDataInitializer {

    @Bean
    CommandLineRunner seedPatients(PetRepository pets) {
        return args -> {
            if (pets.count() == 0) {
                pets.save(new Pet(
                        "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
                        "a1b2c3d4-1111-2222-3333-444455556666",
                        "Барсик", "CAT", "Британская короткошёрстная",
                        "2022-04-15", 4.8, "643094100123456", "seed-pet-1"));
            }
        };
    }
}
