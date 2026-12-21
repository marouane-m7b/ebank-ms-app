package net.mahboub.credit;

import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "credit.events.enabled", havingValue = "true", matchIfMissing = true)
class CreditEventPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(CreditEventPublisher.class);
    private final CreditEventRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final String topic;

    CreditEventPublisher(CreditEventRepository repository, KafkaTemplate<String, String> kafka,
                         JsonMapper json, @Value("${credit.events.topic}") String topic) {
        this.repository = repository;
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
    }

    @Bean
    NewTopic creditEventsTopic() {
        return TopicBuilder.name(topic).partitions(1).replicas(1).build();
    }

    @Scheduled(fixedDelay = 2000)
    void publish() {
        for (CreditEvent event : repository.findFirst50ByOrderByOccurredAtAscIdAsc()) {
            try {
                kafka.send(topic, event.reference.toString(), json.writeValueAsString(event.message()))
                    .get(5, TimeUnit.SECONDS);
                repository.deleteById(event.id);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception failure) {
                LOG.warn("Credit event {} will be retried: {}", event.id, failure.getMessage());
                return;
            }
        }
    }
}
