package ru.vetclinic.billing.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "invoices")
public class Invoice {
    @Id
    private String id;
    private String paymentId;
    private String appointmentId;
    private String ownerId;
    private double amount;
    private String currency;
    private String status; // PENDING, PAID, FAILED, REFUNDED
    private String paymentUrl;
    private String createdAt;
    private String idempotencyKey;

    public Invoice() {}

    public Invoice(String id, String paymentId, String appointmentId, String ownerId, double amount,
                   String currency, String status, String paymentUrl, String createdAt, String idempotencyKey) {
        this.id = id;
        this.paymentId = paymentId;
        this.appointmentId = appointmentId;
        this.ownerId = ownerId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.paymentUrl = paymentUrl;
        this.createdAt = createdAt;
        this.idempotencyKey = idempotencyKey;
    }

    public String getId() { return id; }
    public String getPaymentId() { return paymentId; }
    public String getAppointmentId() { return appointmentId; }
    public String getOwnerId() { return ownerId; }
    public double getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPaymentUrl() { return paymentUrl; }
    public String getCreatedAt() { return createdAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
