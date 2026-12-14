package io.generalagent;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * Activate the host profile and provide this bean to connect a trusted application login.
 * Supply an authenticated numeric principal for every request. Leave CSRF protection enabled.
 */
@FunctionalInterface
public interface HostSecurity {
    void configure(HttpSecurity http) throws Exception;
}
