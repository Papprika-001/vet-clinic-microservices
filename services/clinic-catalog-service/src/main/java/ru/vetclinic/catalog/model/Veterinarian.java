package ru.vetclinic.catalog.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "veterinarians")
public class Veterinarian {
    @Id
    private String id;
    private String fullName;
    private String specialization;
    private String branchId;
    private int experienceYears;

    public Veterinarian() {}

    public Veterinarian(String id, String fullName, String specialization, String branchId, int experienceYears) {
        this.id = id;
        this.fullName = fullName;
        this.specialization = specialization;
        this.branchId = branchId;
        this.experienceYears = experienceYears;
    }

    public String getId() { return id; }
    public String getFullName() { return fullName; }
    public String getSpecialization() { return specialization; }
    public String getBranchId() { return branchId; }
    public int getExperienceYears() { return experienceYears; }
}
