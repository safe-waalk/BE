package com.safewalk.config;

import com.safewalk.climate.ClimateAlertController;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CorsConfigTest {

    @Nested
    @WebMvcTest(ClimateAlertController.class)
    @TestPropertySource(properties = "safewalk.cors.allowed-origins=https://safewalk.example.com, http://localhost:5173")
    class WithAllowedOrigins {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void allowedOriginGetsCorsHeader() throws Exception {
            mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE")
                            .header("Origin", "http://localhost:5173"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        }

        @Test
        void preflightForAllowedOriginSucceeds() throws Exception {
            mockMvc.perform(options("/api/climate/alert")
                            .header("Origin", "https://safewalk.example.com")
                            .header("Access-Control-Request-Method", "GET"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", "https://safewalk.example.com"));
        }

        @Test
        void unknownOriginIsRejected() throws Exception {
            mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE")
                            .header("Origin", "https://evil.example.com"))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @WebMvcTest(ClimateAlertController.class)
    class WithoutAllowedOrigins {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void noCorsHeaderWhenNotConfigured() throws Exception {
            mockMvc.perform(get("/api/climate/alert").param("scenario", "NONE")
                            .header("Origin", "http://localhost:5173"))
                    .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        }
    }
}
