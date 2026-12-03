package ru.vetclinic.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class BillingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createPrepaymentIsIdempotentAndWebhookValidatesSignature() throws Exception {
        String key = "22222222-aaaa-bbbb-cccc-000000000002";
        String req = "{\"appointmentId\":\"appt-1\",\"ownerId\":\"owner-1\",\"amount\":2500.0,\"currency\":\"RUB\"}";

        String resp1 = mockMvc.perform(post("/internal/v1/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(req))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String resp2 = mockMvc.perform(post("/internal/v1/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(req))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(resp2).isEqualTo(resp1);

        JsonNode node = objectMapper.readTree(resp1);
        String paymentId = node.get("paymentId").asText();

        mockMvc.perform(post("/api/v1/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentId\":\"" + paymentId + "\",\"status\":\"SUCCEEDED\",\"signature\":\"bad\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }
}
