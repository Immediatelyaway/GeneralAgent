package io.generalagent;

import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.context.annotation.Configuration;

/** Loopback demo only. A host application supplies its own authenticated numeric Principal. */
@Configuration
@Profile("!host")
class DemoSecurity {
    @Bean
    ApplicationRunner createDemoAccount(JdbcClient db) {
        return args -> db.sql("INSERT INTO sys_user(id) VALUES (1) ON DUPLICATE KEY UPDATE id=id").update();
    }

    @Bean
    InMemoryUserDetailsManager demoUser(@Value("${AGENT_DEMO_PASSWORD}") String password) {
        if (password.length()<16) throw new IllegalArgumentException("Set AGENT_DEMO_PASSWORD (16+ characters)");
        return new InMemoryUserDetailsManager(User.withUsername("1")
                .password("{bcrypt}" + new BCryptPasswordEncoder().encode(password)).roles("USER").build());
    }
    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults()).build();
    }
}
