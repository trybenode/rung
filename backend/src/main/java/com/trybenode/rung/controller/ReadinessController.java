package com.trybenode.rung.controller;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Readiness exposes no configuration or upstream error details. */
@RestController
public class ReadinessController {
    private final DataSource dataSource;
    private final URI agentHealth;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    public ReadinessController(DataSource dataSource, @Value("${rung.agent.url:http://127.0.0.1:8091}") String agentUrl) {
        this.dataSource = dataSource;
        this.agentHealth = URI.create(agentUrl.replaceAll("/+$", "") + "/health");
    }

    @GetMapping("/ready")
    public Map<String, String> ready() {
        try {
            try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
                statement.setQueryTimeout(2);
                statement.execute("SELECT 1");
            }
            var request = HttpRequest.newBuilder(agentHealth).timeout(Duration.ofSeconds(1)).GET().build();
            if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() != 200) throw new IllegalStateException();
            return Map.of("status", "UP");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (Exception error) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Service is not ready");
    }
}
