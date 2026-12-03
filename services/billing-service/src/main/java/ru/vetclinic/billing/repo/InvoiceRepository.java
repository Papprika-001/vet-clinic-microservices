package ru.vetclinic.billing.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.vetclinic.billing.model.Invoice;

import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, String> {
    Optional<Invoice> findByIdempotencyKey(String idempotencyKey);
    Optional<Invoice> findByPaymentId(String paymentId);
    List<Invoice> findByOwnerId(String ownerId);
}
