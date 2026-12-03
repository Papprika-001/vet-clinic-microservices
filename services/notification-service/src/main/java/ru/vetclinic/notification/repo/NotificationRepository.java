package ru.vetclinic.notification.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.notification.model.NotificationRecord;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<NotificationRecord, String> {
    List<NotificationRecord> findByRecipientId(String recipientId);
    Optional<NotificationRecord> findByIdempotencyKey(String idempotencyKey);
}
