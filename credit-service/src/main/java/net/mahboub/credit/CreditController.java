package net.mahboub.credit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/credits")
class CreditController {
    record Submission(@NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2)
                      BigDecimal amount, @Min(1) @Max(360) int months) {}
    record Decision(@NotNull CreditRequest.Status status, @NotBlank @Size(max = 500) String reason) {}
    record Credit(UUID reference, BigDecimal amount, int months, CreditRequest.Channel channel,
                  CreditRequest.Status status, Instant submittedAt, Instant decidedAt, String reason) {
        static Credit from(CreditRequest request) {
            return new Credit(request.reference, request.amount, request.months, request.channel,
                request.status, request.submittedAt, request.decidedAt, request.reason);
        }
    }
    record Dashboard(long pending, long approved, long rejected, Double averageDecisionSeconds) {}

    private final CreditRepository repository;

    private final CreditEventRepository events;

    private final TelegramLinkRepository links;

    CreditController(CreditRepository repository, CreditEventRepository events, TelegramLinkRepository links) {
        this.links = links;
        this.events = events;
        this.repository = repository;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('client')")
    @Transactional
    public Credit submit(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Submission submission) {
        CreditRequest credit = repository.save(new CreditRequest(jwt.getSubject(), submission.amount(),
            submission.months(), CreditRequest.Channel.ANGULAR));
        events.save(new CreditEvent(credit, "CREATED"));
        return Credit.from(credit);
    }

    record LinkCode(UUID code, Instant expiresAt) {}

    @PostMapping("/telegram-link")
    @PreAuthorize("hasRole('client')")
    @Transactional
    public LinkCode telegramLink(@AuthenticationPrincipal Jwt jwt) {
        var link = links.findById(jwt.getSubject()).orElseGet(() -> new TelegramLink(jwt.getSubject()));
        link.code = UUID.randomUUID();
        link.expiresAt = Instant.now().plus(Duration.ofMinutes(5));
        links.save(link);
        return new LinkCode(link.code, link.expiresAt);
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('client')")
    List<Credit> mine(@AuthenticationPrincipal Jwt jwt) {
        return repository.findByOwnerOrderBySubmittedAtDesc(jwt.getSubject()).stream()
            .map(Credit::from).toList();
    }

    @GetMapping("/mine/{reference}")
    @PreAuthorize("hasRole('client')")
    Credit mine(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID reference) {
        return repository.findByReferenceAndOwner(reference, jwt.getSubject()).map(Credit::from)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping
    @PreAuthorize("hasRole('conseiller')")
    List<Credit> list(@RequestParam(required = false) LocalDate from,
                      @RequestParam(required = false) LocalDate to) {
        return during(from, to).stream().map(Credit::from).toList();
    }

    @GetMapping("/dashboard")
    @PreAuthorize("hasRole('conseiller')")
    Dashboard dashboard(@RequestParam(required = false) LocalDate from,
                        @RequestParam(required = false) LocalDate to) {
        long pending = 0;
        long approved = 0;
        long rejected = 0;
        double seconds = 0;
        for (CreditRequest credit : during(from, to)) {
            switch (credit.status) {
                case PENDING -> pending++;
                case APPROVED -> approved++;
                case REJECTED -> rejected++;
            }
            if (credit.decidedAt != null) {
                seconds += Duration.between(credit.submittedAt, credit.decidedAt).toMillis() / 1000.0;
            }
        }
        long decided = approved + rejected;
        return new Dashboard(pending, approved, rejected, decided == 0 ? null : seconds / decided);
    }

    @PostMapping("/{reference}/decision")
    @PreAuthorize("hasRole('conseiller')")
    @Transactional
    public Credit decide(@PathVariable UUID reference, @Valid @RequestBody Decision decision) {
        CreditRequest credit = repository.lockByReference(reference)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        credit.decide(decision.status(), decision.reason());
        events.save(new CreditEvent(credit, "DECIDED"));
        return Credit.from(credit);
    }

    private List<CreditRequest> during(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date range");
        }
        Instant start = from == null ? Instant.EPOCH : from.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = to == null ? Instant.parse("9999-01-01T00:00:00Z")
            : to.atStartOfDay().toInstant(ZoneOffset.UTC).plus(Duration.ofDays(1));
        return repository.findBySubmittedAtGreaterThanEqualAndSubmittedAtLessThanOrderBySubmittedAtDesc(start, end);
    }
}
