package net.mahboub.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:credit-test",
    "credit.events.enabled=false",
    "spring.kafka.admin.auto-create=false"
})
@Transactional
class CreditWorkflowTest {
    @Autowired CreditController controller;
    @Autowired CreditEventRepository events;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void isolatesCustomerRequestsAndKeepsFinalDecision() {
        Jwt owner = authenticate("owner", "client");
        var submitted = controller.submit(owner, new CreditController.Submission(new BigDecimal("1200"), 12));
        assertThat(submitted.status()).isEqualTo(CreditRequest.Status.PENDING);
        assertThat(controller.mine(owner)).hasSize(1);
        assertThatThrownBy(() -> controller.mine(authenticate("other", "client"), submitted.reference()))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
        assertThatThrownBy(() -> controller.dashboard(null, null)).isInstanceOf(AccessDeniedException.class);
        authenticate("advisor", "conseiller");
        controller.decide(submitted.reference(),
            new CreditController.Decision(CreditRequest.Status.APPROVED, "Dossier complet"));
        assertThatThrownBy(() -> controller.decide(submitted.reference(),
            new CreditController.Decision(CreditRequest.Status.REJECTED, "Autre décision")))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode().value()).isEqualTo(409));

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(controller.dashboard(today, today).approved()).isEqualTo(1);
        assertThat(controller.dashboard(today.plusDays(1), null).approved()).isZero();
        assertThat(events.findFirst50ByOrderByOccurredAtAscIdAsc()).extracting(event -> event.type)
            .containsExactly("CREATED", "DECIDED");
        authenticate("owner", "client");
        assertThat(controller.mine(owner, submitted.reference()).reason()).isEqualTo("Dossier complet");
    }

    private Jwt authenticate(String subject, String role) {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject(subject).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
            List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        return jwt;
    }
}
