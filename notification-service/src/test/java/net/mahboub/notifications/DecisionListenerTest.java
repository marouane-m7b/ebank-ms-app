package net.mahboub.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:notifications-test",
    "notifications.listener.enabled=false"
})
class DecisionListenerTest {
    @Autowired DecisionListener listener;
    @Autowired NotificationRepository repository;
    @Autowired JsonMapper json;

    @Test
    void ignoresCreationAndDeduplicatesDecision() {
        UUID reference = UUID.randomUUID();
        Instant now = Instant.now();
        listener.consume(json.writeValueAsString(new DecisionListener.Event(
            UUID.randomUUID(), reference, now, "owner", "CREATED", "PENDING", "TELEGRAM")));
        var decision = json.writeValueAsString(new DecisionListener.Event(
            UUID.randomUUID(), reference, now, "owner", "DECIDED", "APPROVED", "TELEGRAM"));
        listener.consume(decision);
        listener.consume(decision);
        assertThat(repository.findByOwnerOrderByOccurredAtDesc("owner")).hasSize(1);
        assertThat(repository.findByOwnerOrderByOccurredAtDesc("different-owner")).isEmpty();
    }
}
