package ru.vetclinic.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CatalogControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void listServicesReturnsSeededCatalog() throws Exception {
        mockMvc.perform(get("/api/v1/catalog/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].price").value(9999.0))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void validateSlotReturnsPriceAndDuration() throws Exception {
        mockMvc.perform(get("/internal/v1/catalog/validate-slot")
                        .param("vetId", "3fa85f64-5717-4562-b3fc-2c963f66afa6")
                        .param("serviceId", "7c9e6679-7425-40de-944b-e07fc1f90ae7")
                        .param("slotStart", "2026-12-10T10:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.price").value(2500.0))
                .andExpect(jsonPath("$.durationMinutes").value(30));
    }

    @Test
    void unknownVetReturnsProblemDetails404() throws Exception {
        mockMvc.perform(get("/internal/v1/catalog/veterinarians/00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.status").value(404));
    }
}
