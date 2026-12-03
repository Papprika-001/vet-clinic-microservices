package ru.vetclinic.appointment.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class DownstreamClients {

    private static final Logger log = LoggerFactory.getLogger(DownstreamClients.class);
    private final RestClient restClient = RestClient.create();

    private final String patientUrl;
    private final String catalogUrl;
    private final String billingUrl;
    private final String brokerUrl;

    public DownstreamClients(
            @Value("${services.patient-url}") String patientUrl,
            @Value("${services.catalog-url}") String catalogUrl,
            @Value("${services.billing-url}") String billingUrl,
            @Value("${services.broker-url}") String brokerUrl) {
        this.patientUrl = patientUrl;
        this.catalogUrl = catalogUrl;
        this.billingUrl = billingUrl;
        this.brokerUrl = brokerUrl;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> verifyPet(String petId, String ownerId) {
        return restClient.get()
                .uri(patientUrl + "/internal/v1/pets/{petId}/verify?ownerId={ownerId}", petId, ownerId)
                .retrieve()
                .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> validateSlot(String vetId, String serviceId, String slotStart) {
        return restClient.get()
                .uri(catalogUrl + "/internal/v1/catalog/validate-slot?vetId={vetId}&serviceId={serviceId}&slotStart={slotStart}",
                        vetId, serviceId, slotStart)
                .retrieve()
                .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createPrepayment(String idempotencyKey, Map<String, Object> payload) {
        return restClient.post()
                .uri(billingUrl + "/internal/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(Map.class);
    }

    public void publishEvent(String topic, Map<String, Object> envelope) {
        try {
            restClient.post()
                    .uri(brokerUrl + "/topics/{topic}/events", topic)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(envelope)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Event broker unavailable for topic [{}]: {}", topic, ex.getMessage());
        }
    }
}
