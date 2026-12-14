package io.generalagent;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("host")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class HostIntegrationTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",mysql::getJdbcUrl);
        r.add("spring.datasource.username",mysql::getUsername);
        r.add("spring.datasource.password",mysql::getPassword);
        r.add("AI_ENCRYPTION_KEY",()->Base64.getEncoder().encodeToString(new byte[32]));
    }

    @TestConfiguration
    static class Host {
        @Bean HostSecurity login() {
            // Test principals are inserted by Spring Security's request postprocessor.
            return http -> http.httpBasic(basic -> basic.realmName("example"));
        }
    }

    @Autowired JdbcClient db;
    @Autowired MockMvc mvc;

    @Test void requiresHostLoginAndIsolatesSessions() throws Exception {
        assertThat(db.sql("SELECT COUNT(*) FROM sys_user").query(Long.class).single()).isZero();
        db.sql("INSERT INTO sys_user (id) VALUES (41), (42)").update();
        String chats = "/api/v1/agent/chats";
        mvc.perform(get(chats)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/csrf").with(user("41"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty());
        mvc.perform(post(chats).with(user("41")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(chats).with(user("41")).with(csrf())
                .contentType("application/json").content("{\"title\":\"host example\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get(chats).with(user("41"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].title").value("host example"));
        mvc.perform(get(chats).with(user("42"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }
}
