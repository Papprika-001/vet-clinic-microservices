package ru.vetclinic.patient.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "medical_records")
public class MedicalRecord {
    @Id
    private String id;
    private String petId;
    private String appointmentId;
    private String vetId;
    private String vetFullName;
    private String diagnosis;
    private String prescription;
    private String createdAt;
    private String idempotencyKey;

    public MedicalRecord() {}

    public MedicalRecord(String id, String petId, String appointmentId, String vetId,
                         String vetFullName, String diagnosis, String prescription,
                         String createdAt, String idempotencyKey) {
        this.id = id;
        this.petId = petId;
        this.appointmentId = appointmentId;
        this.vetId = vetId;
        this.vetFullName = vetFullName;
        this.diagnosis = diagnosis;
        this.prescription = prescription;
        this.createdAt = createdAt;
        this.idempotencyKey = idempotencyKey;
    }

    public String getId() { return id; }
    public String getPetId() { return petId; }
    public String getAppointmentId() { return appointmentId; }
    public String getVetId() { return vetId; }
    public String getVetFullName() { return vetFullName; }
    public String getDiagnosis() { return diagnosis; }
    public String getPrescription() { return prescription; }
    public String getCreatedAt() { return createdAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
