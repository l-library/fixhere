package com.fixhere.locations;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LocationControllerTest {
    @Test
    void mapReturnsExplicitNoContentOrTheConfiguredMap() throws Exception {
        var service = mock(LocationService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LocationController(service)).build();
        mvc.perform(get("/api/v1/map")).andExpect(status().isNoContent()).andExpect(content().string(""));

        UUID fileId = UUID.randomUUID();
        when(service.currentMap()).thenReturn(new LocationService.MapView(1, fileId, Instant.now(), UUID.randomUUID()));
        mvc.perform(get("/api/v1/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.fileId").value(fileId.toString())).andExpect(jsonPath("$.version").value(1));
    }
}
