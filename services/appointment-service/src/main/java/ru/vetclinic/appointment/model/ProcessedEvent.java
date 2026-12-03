package ru.vetclinic.appointment.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "processed_events")
public class ProcessedEvent {
    @Id
    private String eventId;
    private String processedAt;

    public ProcessedEvent() {}
    public ProcessedEvent(String eventId, String processedAt) {
        this.eventId = eventId;
        this.processedAt = processedAt;
    }
    public String getEventId() { return eventId; }
    public String getProcessedAt() { return processedAt; }
}
