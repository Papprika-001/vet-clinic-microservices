package ru.vetclinic.notification.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "notifications")
public class NotificationRecord {
    @Id
    private String id;
    private String recipientId;
    private String channel;
    private String templateCode;
    private String status;
    private String sentAt;
    private String idempotencyKey;

    public NotificationRecord() {}

    public NotificationRecord(String id, String recipientId, String channel, String templateCode,
                              String status, String sentAt, String idempotencyKey) {
        this.id = id;
        this.recipientId = recipientId;
        this.channel = channel;
        this.templateCode = templateCode;
        this.status = status;
        this.sentAt = sentAt;
        this.idempotencyKey = idempotencyKey;
    }

    public String getId() { return id; }
    public String getRecipientId() { return recipientId; }
    public String getChannel() { return channel; }
    public String getTemplateCode() { return templateCode; }
    public String getStatus() { return status; }
    public String getSentAt() { return sentAt; }
    public String getIdempotencyKey() { return idempotencyKey; }
}
