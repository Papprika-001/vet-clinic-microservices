package ru.vetclinic.patient.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "pets")
public class Pet {
    @Id
    private String id;
    private String ownerId;
    private String name;
    private String species;
    private String breed;
    private String birthDate;
    private Double weightKg;
    private String microchipNumber;
    private String idempotencyKey;

    public Pet() {}

    public Pet(String id, String ownerId, String name, String species, String breed,
               String birthDate, Double weightKg, String microchipNumber, String idempotencyKey) {
        this.id = id;
        this.ownerId = ownerId;
        this.name = name;
        this.species = species;
        this.breed = breed;
        this.birthDate = birthDate;
        this.weightKg = weightKg;
        this.microchipNumber = microchipNumber;
        this.idempotencyKey = idempotencyKey;
    }

    public String getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public String getName() { return name; }
    public String getSpecies() { return species; }
    public String getBreed() { return breed; }
    public String getBirthDate() { return birthDate; }
    public Double getWeightKg() { return weightKg; }
    public String getMicrochipNumber() { return microchipNumber; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
