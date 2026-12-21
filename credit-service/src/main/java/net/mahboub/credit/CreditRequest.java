package net.mahboub.credit;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Entity
class CreditRequest {
    enum Status { PENDING, APPROVED, REJECTED }
    enum Channel { ANGULAR, TELEGRAM }

    @Id UUID reference;
    @Version Long version;
    @Column(nullable = false) String owner;
    @Column(nullable = false, precision = 14, scale = 2) BigDecimal amount;
    int months;
    @Enumerated(EnumType.STRING) Channel channel;
    @Enumerated(EnumType.STRING) Status status;
    Instant submittedAt;
    Instant decidedAt;
    @Column(length = 500) String reason;

    protected CreditRequest() {}

    CreditRequest(String owner, BigDecimal amount, int months, Channel channel) {
        this.reference = UUID.randomUUID();
        this.owner = owner;
        this.amount = amount;
        this.months = months;
        this.channel = channel;
        this.status = Status.PENDING;
        this.submittedAt = Instant.now();
    }

    void decide(Status decision, String reason) {
        if (decision == Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A final decision is required");
        }
        if (status != Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Request already decided");
        }
        status = decision;
        this.reason = reason.strip();
        decidedAt = Instant.now();
    }
}
