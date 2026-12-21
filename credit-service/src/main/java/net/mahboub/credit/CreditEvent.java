package net.mahboub.credit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

@Entity
class CreditEvent {
    @Id UUID id;
    UUID reference;
    Instant occurredAt;
    @Column(nullable = false) String owner;
    @Column(nullable = false) String type;
    @Column(nullable = false) String status;
    @Column(nullable = false) String channel;

    protected CreditEvent() {}

    CreditEvent(CreditRequest credit, String type) {
        id = UUID.randomUUID();
        reference = credit.reference;
        occurredAt = credit.decidedAt == null ? credit.submittedAt : credit.decidedAt;
        owner = credit.owner;
        this.type = type;
        status = credit.status.name();
        channel = credit.channel.name();
    }

    record Message(UUID id, UUID reference, Instant occurredAt, String owner,
                   String type, String status, String channel) {}

    Message message() {
        return new Message(id, reference, occurredAt, owner, type, status, channel);
    }
}
