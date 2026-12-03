package ru.vetclinic.appointment.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "appointments")
public class Appointment {
    @Id
    private String id;
    private String ownerId;
    private String petId;
    private String vetId;
    private String serviceId;
    private String slotStart;
    private String slotEnd;
    private String status; // PENDING_PAYMENT, CONFIRMED, COMPLETED, CANCELLED, EXPIRED
    private double price;
    private String currency;
    private String paymentId;
    private String paymentUrl;
    private String expiresAt;
    private String idempotencyKey;

    public Appointment() {}

    public Appointment(String id, String ownerId, String petId, String vetId, String serviceId,
                       String slotStart, String slotEnd, String status, double price, String currency,
                       String paymentId, String paymentUrl, String expiresAt, String idempotencyKey) {
        this.id = id;
        this.ownerId = ownerId;
        this.petId = petId;
        this.vetId = vetId;
        this.serviceId = serviceId;
        this.slotStart = slotStart;
        this.slotEnd = slotEnd;
        this.status = status;
        this.price = price;
        this.currency = currency;
        this.paymentId = paymentId;
        this.paymentUrl = paymentUrl;
        this.expiresAt = expiresAt;
        this.idempotencyKey = idempotencyKey;
    }

    public String getId() { return id; }
    public String getOwnerId() { return ownerId; }
    public String getPetId() { return petId; }
    public String getVetId() { return vetId; }
    public String getServiceId() { return serviceId; }
    public String getSlotStart() { return slotStart; }
    public String getSlotEnd() { return slotEnd; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public double getPrice() { return price; }
    public String getCurrency() { return currency; }
    public String getPaymentId() { return paymentId; }
    public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
    public String getPaymentUrl() { return paymentUrl; }
    public void setPaymentUrl(String paymentUrl) { this.paymentUrl = paymentUrl; }
    public String getExpiresAt() { return expiresAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
