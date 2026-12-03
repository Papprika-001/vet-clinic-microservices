package ru.vetclinic.patient;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PatientControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void verifySeededPetOwnershipSucceeds() throws Exception {
        mockMvc.perform(get("/internal/v1/pets/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d/verify")
                        .param("ownerId", "a1b2c3d4-1111-2222-3333-444455556666"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exists").value(true))
                .andExpect(jsonPath("$.belongsToOwner").value(true))
                .andExpect(jsonPath("$.petName").value("Барсик"));
    }

    @Test
    void createPetIsIdempotent() throws Exception {
        String key = "11111111-aaaa-bbbb-cccc-000000000001";
        String body = "{\"name\":\"Рекс\",\"species\":\"DOG\",\"breed\":\"Корги\"}";

        String first = mockMvc.perform(post("/api/v1/pets")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(post("/api/v1/pets")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        org.assertj.core.api.Assertions.assertThat(second).isEqualTo(first);
    }
}
