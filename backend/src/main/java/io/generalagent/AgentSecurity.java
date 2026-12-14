package io.generalagent;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AgentSecurity {
    // Require an explicit host integration. Do not fall back to the demo user in host mode.
    @Bean
    @Profile("host")
    SecurityFilterChain hostFilterChain(HttpSecurity http, HostSecurity identity) throws Exception {
        identity.configure(http);
        return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).build();
    }

    @GetMapping("/api/v1/auth/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }
}
