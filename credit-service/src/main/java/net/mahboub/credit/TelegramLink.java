package net.mahboub.credit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

@Entity
class TelegramLink {
    @Id String owner;
    @Column(unique = true) UUID code;
    Instant expiresAt;
    @Column(unique = true) Long telegramUser;

    protected TelegramLink() {}

    TelegramLink(String owner) {
        this.owner = owner;
    }
}

interface TelegramLinkRepository extends JpaRepository<TelegramLink, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TelegramLink> findByCode(UUID code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TelegramLink> findByTelegramUser(Long telegramUser);
}
