package net.mahboub.ebankbot.telegram;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.math.BigDecimal;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
class TelegramCreditFlow {
    private record Draft(UUID reference, BigDecimal amount, int months, Instant expiresAt) {}
    private record Token(String access_token) {}

    private final Map<Long, Draft> drafts = new ConcurrentHashMap<>();
    private final RestClient rest = RestClient.create();
    private final String tokenUri;
    private final String creditOrigin;
    private final String secret;

    TelegramCreditFlow(@Value("${credit.telegram.token-uri:http://localhost:8080/realms/ebank/protocol/openid-connect/token}") String tokenUri,
                       @Value("${credit.url:http://localhost:8059}") String creditOrigin,
                       @Value("${credit.telegram.secret:local-telegram-demo-secret}") String secret) {
        this.tokenUri = tokenUri;
        this.creditOrigin = creditOrigin;
        this.secret = secret;
    }

    String handle(long sender, String input) {
        String[] parts = input.strip().split("\\s+");
        return switch (parts[0]) {
            case "/credit" -> draft(sender, parts);
            case "/confirmer" -> confirm(sender);
            case "/annuler" -> {
                drafts.remove(sender);
                yield "Brouillon annulé.";
            }
            case "/lier" -> {
                if (parts.length != 2 || !validReference(parts[1])) yield "Utilisez /lier CODE depuis Angular.";
                yield invoke("link_telegram", Map.of("telegramUser", sender, "code", parts[1]));
            }
            case "/statut" -> {
                if (parts.length != 2 || !validReference(parts[1])) yield "Utilisez /statut RÉFÉRENCE.";
                yield invoke("telegram_credit_status", Map.of("telegramUser", sender, "reference", parts[1]));
            }
            default -> null;
        };
    }

    static boolean isCreditCommand(String input) {
        String command = input.strip().split("\\s+", 2)[0];
        return switch (command) {
            case "/credit", "/confirmer", "/annuler", "/lier", "/statut" -> true;
            default -> false;
        };
    }

    private String draft(long sender, String[] parts) {
        if (parts.length != 3 || !parts[1].matches("[0-9]{1,12}([.,][0-9]{1,2})?")
                || !parts[2].matches("[0-9]{1,3}")) {
            return "Utilisez /credit MONTANT MOIS, par exemple /credit 1200 12.";
        }
        BigDecimal amount = new BigDecimal(parts[1].replace(',', '.'));
        int months = Integer.parseInt(parts[2]);
        if (amount.signum() <= 0 || months < 1 || months > 360) {
            return "Le montant doit être positif et la durée comprise entre 1 et 360 mois.";
        }
        Instant now = Instant.now();
        drafts.values().removeIf(existing -> existing.expiresAt().isBefore(now));
        drafts.put(sender, new Draft(UUID.randomUUID(), amount, months, now.plus(Duration.ofMinutes(10))));
        return "Montant " + amount.toPlainString() + ", durée " + months
            + " mois. Envoyez /confirmer pour déposer ou /annuler pour abandonner.";
    }

    private String confirm(long sender) {
        Draft draft = drafts.get(sender);
        if (draft == null || draft.expiresAt().isBefore(Instant.now())) {
            return "Aucun brouillon actif. Utilisez /credit MONTANT MOIS.";
        }
        String result = invoke("submit_telegram_credit", Map.of("telegramUser", sender,
            "reference", draft.reference().toString(), "amount", draft.amount(), "months", draft.months()));
        if (validReference(result)) {
            drafts.remove(sender, draft);
            return "Demande déposée. Référence " + result;
        }
        return result;
    }

    private String invoke(String tool, Map<String, Object> arguments) {
        try {
            var form = new LinkedMultiValueMap<String, String>();
            form.add("grant_type", "client_credentials");
            Token token = rest.post().uri(tokenUri)
                .headers(headers -> headers.setBasicAuth("ebank-telegram", secret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Token.class);
            if (token == null || token.access_token() == null) {
                return "Service de crédit indisponible. Réessayez.";
            }
            var transport = HttpClientStreamableHttpTransport.builder(creditOrigin)
                .endpoint("/mcp")
                .connectTimeout(Duration.ofSeconds(4))
                .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer " + token.access_token()))
                .build();
            var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(8))
                .initializationTimeout(Duration.ofSeconds(8)).build();
            try {
                client.initialize();
                var result = client.callTool(new McpSchema.CallToolRequest(tool, arguments));
                if (Boolean.TRUE.equals(result.isError())) {
                    return "Demande impossible. Vérifiez votre association et les informations saisies.";
                }
                if (!result.content().isEmpty() && result.content().getFirst() instanceof McpSchema.TextContent text) {
                    return text.text().replaceAll("^\\\"|\\\"$", "");
                }
                return "Service de crédit indisponible. Réessayez.";
            } finally {
                client.close();
            }
        } catch (RuntimeException error) {
            return "Service de crédit indisponible. Réessayez.";
        }
    }

    private boolean validReference(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
