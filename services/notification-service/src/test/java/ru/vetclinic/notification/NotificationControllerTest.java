package ru.vetclinic.notification;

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
class NotificationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void consumesAppointmentConfirmedEventIdempotently() throws Exception {
        String event = "{\"eventId\":\"evt-notif-1\",\"eventType\":\"appointment.confirmed\",\"payload\":{\"ownerId\":\"a1b2c3d4-1111-2222-3333-444455556666\"}}";

        mockMvc.perform(post("/internal/events").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isOk());
        mockMvc.perform(post("/internal/events").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].templateCode").value("APPOINTMENT_CONFIRMED"));
    }
}
