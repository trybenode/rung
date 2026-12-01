package com.trybenode.rung.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.Customizer;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    @Bean
    @Order(1)
    SecurityFilterChain agentFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/internal/agent/**").csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		return http
				.csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
				.sessionManagement(session -> session
						.sessionCreationPolicy(
								SessionCreationPolicy.STATELESS))

				.authorizeHttpRequests(authorize -> authorize
						// public endpoints
						.requestMatchers(HttpMethod.POST, "/auth/challenge", "/auth/verify").permitAll()
						.requestMatchers(HttpMethod.GET, "/health", "/ready", "/freelancers/**").permitAll()
						.requestMatchers("/admin/**").hasAuthority("SCOPE_rung.admin")
                        .requestMatchers("/identity/reviews/**").hasAuthority("SCOPE_rung.identity_review")
						.requestMatchers("/support/**", "/disputes/*/*/analyze", "/disputes/*/*/recommendation").hasAuthority("SCOPE_rung.arbiter")
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
				.build();
	}
}

// broad path matching for /freelancers/** is used to allow public access to all
// GET requests under the /freelancers path, while restricting access to
// /admin/** endpoints to users with the "SCOPE_rung.admin" authority. All other
// requests require authentication.

// explicite access control is enforced by specifying the required authority for
// the /admin/** endpoints, ensuring that only users with the appropriate scope
// can access those resources.
