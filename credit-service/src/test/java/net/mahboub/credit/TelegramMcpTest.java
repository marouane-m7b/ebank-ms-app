package net.mahboub.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:credit-mcp-test",
    "credit.events.enabled=false",
    "spring.kafka.admin.auto-create=false"
})
class TelegramMcpTest {
    @LocalServerPort int port;
    @MockitoBean JwtDecoder decoder;
    @Autowired TelegramLinkRepository links;
    @Autowired CreditRepository requests;
    @Autowired CreditEventRepository events;

    @Test
    void linksSenderAndSubmitsOnlyOneCreditOnRetry() {
        when(decoder.decode("telegram-test")).thenReturn(Jwt.withTokenValue("telegram-test")
            .header("alg", "RS256").subject("service").claim("azp", "ebank-telegram").build());
        var link = new TelegramLink("customer");
        link.code = UUID.randomUUID();
        link.expiresAt = Instant.now().plusSeconds(60);
        links.save(link);

        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
            .endpoint("/mcp")
            .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer telegram-test"))
            .build();
        var client = McpClient.sync(transport).build();
        try {
            client.initialize();
            var linked = client.callTool(new McpSchema.CallToolRequest("link_telegram",
                Map.of("telegramUser", 1234L, "code", link.code.toString())));
            assertThat(linked.isError()).isFalse();
            assertThat(requests.count()).isZero();
            UUID reference = UUID.randomUUID();
            var submission = new McpSchema.CallToolRequest("submit_telegram_credit",
                Map.of("telegramUser", 1234L, "reference", reference.toString(), "amount", 1200, "months", 12));
            assertThat(client.callTool(submission).isError()).isFalse();
            assertThat(client.callTool(submission).isError()).isFalse();
            assertThat(requests.findByReferenceAndOwner(reference, "customer")).isPresent();
            var status = client.callTool(new McpSchema.CallToolRequest("telegram_credit_status",
                Map.of("telegramUser", 1234L, "reference", reference.toString())));
            assertThat(status.content()).singleElement().asString().contains("PENDING");
            assertThat(events.count()).isEqualTo(1);
        } finally {
            client.close();
        }
    }
}
