package net.mahboub.ebankbot.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TelegramCreditFlowTest {
    private final TelegramCreditFlow flow = new TelegramCreditFlow(
        "http://localhost:1", "http://localhost:1", "test");

    @Test
    void showsSummaryAndAllowsOnlyTheSenderToConfirm() {
        assertThat(flow.handle(10, "/credit 1250,50 24"))
            .contains("1250.50", "24 mois", "/confirmer");
        assertThat(flow.handle(11, "/confirmer")).contains("Aucun brouillon actif");
        assertThat(flow.handle(10, "/annuler")).contains("annulé");
        assertThat(flow.handle(10, "/confirmer")).contains("Aucun brouillon actif");
    }

    @Test
    void invalidInputCreatesNoDraft() {
        assertThat(flow.handle(10, "/credit 0 12")).contains("positif");
        assertThat(flow.handle(10, "/credit 1200 361")).contains("360");
        assertThat(flow.handle(10, "/confirmer")).contains("Aucun brouillon actif");
    }
}
