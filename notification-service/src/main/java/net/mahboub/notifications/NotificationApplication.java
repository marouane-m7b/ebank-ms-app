package net.mahboub.notifications;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
public class NotificationApplication {
    public static void main(String[] args) {
        SpringApplication.run(NotificationApplication.class, args);
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
            if (realm != null && realm.get("roles") instanceof List<?> roles && roles.contains("client")) {
                return List.of(new SimpleGrantedAuthority("ROLE_client"));
            }
            return List.of();
        });
        return http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(requests -> requests.anyRequest().hasRole("client"))
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
            .build();
    }
}

@Entity
class Notification {
    @Id UUID id;
    @Column(nullable = false) String owner;
    @Column(nullable = false) UUID reference;
    @Column(nullable = false) Instant occurredAt;
    @Column(nullable = false) String status;
}

interface NotificationRepository extends JpaRepository<Notification, UUID> {
    List<Notification> findByOwnerOrderByOccurredAtDesc(String owner);
}

@Service
class DecisionListener {
    record Event(UUID id, UUID reference, Instant occurredAt, String owner,
                 String type, String status, String channel) {}

    private final JdbcTemplate database;
    private final JsonMapper json;

    DecisionListener(JdbcTemplate database, JsonMapper json) {
        this.database = database;
        this.json = json;
    }

    @KafkaListener(topics = "${credit.events.topic}", autoStartup = "${notifications.listener.enabled:true}")
    void consume(String payload) {
        Event event = json.readValue(payload, Event.class);
        if ("DECIDED".equals(event.type())) {
            database.update("""
                merge into notification (id, owner, reference, occurred_at, status) key(id)
                values (?, ?, ?, ?, ?)
                """, event.id(), event.owner(), event.reference(), event.occurredAt(), event.status());
        }
    }
}

@RestController
class NotificationController {
    record View(UUID id, UUID reference, Instant occurredAt, String status) {}

    private final NotificationRepository repository;

    NotificationController(NotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/notifications")
    List<View> mine(@AuthenticationPrincipal Jwt jwt) {
        return repository.findByOwnerOrderByOccurredAtDesc(jwt.getSubject()).stream()
            .map(note -> new View(note.id, note.reference, note.occurredAt, note.status)).toList();
    }
}
