package net.mahboub.credit;

import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TelegramCreditTools {
    private final TelegramLinkRepository links;
    private final CreditRepository credit;
    private final CreditEventRepository events;
    private final Validator validator;

    TelegramCreditTools(TelegramLinkRepository links, CreditRepository credit,
                        CreditEventRepository events, Validator validator) {
        this.links = links;
        this.credit = credit;
        this.events = events;
        this.validator = validator;
    }

    @McpTool(name = "link_telegram", description = "Bind the Telegram sender to a one-time E-Bank code")
    @Transactional
    public String linkTelegram(long telegramUser, String code) {
        TelegramLink link = links.findByCode(UUID.fromString(code))
            .filter(candidate -> candidate.expiresAt.isAfter(Instant.now()))
            .orElseThrow(() -> new IllegalArgumentException("Code invalide ou expiré"));
        links.findByTelegramUser(telegramUser).filter(existing -> !existing.owner.equals(link.owner))
            .ifPresent(existing -> { throw new IllegalArgumentException("Compte déjà associé"); });
        link.telegramUser = telegramUser;
        link.code = null;
        link.expiresAt = null;
        return "Compte Telegram associé.";
    }

    @McpTool(name = "submit_telegram_credit", description = "Submit a confirmed credit request for a linked sender")
    @Transactional
    public String submitTelegramCredit(long telegramUser, String reference, BigDecimal amount, int months) {
        String owner = owner(telegramUser);
        var submission = new CreditController.Submission(amount, months);
        if (!validator.validate(submission).isEmpty()) {
            throw new IllegalArgumentException("Montant ou durée invalide");
        }
        UUID id = UUID.fromString(reference);
        var previous = credit.findById(id);
        if (previous.isPresent()) {
            CreditRequest request = previous.get();
            if (!request.owner.equals(owner) || request.channel != CreditRequest.Channel.TELEGRAM
                || request.amount.compareTo(amount) != 0 || request.months != months) {
                throw new IllegalArgumentException("Référence déjà utilisée");
            }
            return id.toString();
        }
        var request = new CreditRequest(owner, amount, months, CreditRequest.Channel.TELEGRAM);
        request.reference = id;
        credit.save(request);
        events.save(new CreditEvent(request, "CREATED"));
        return id.toString();
    }

    @McpTool(name = "telegram_credit_status", description = "Find a credit status belonging to the linked sender")
    @Transactional
    public String telegramCreditStatus(long telegramUser, String reference) {
        return credit.findByReferenceAndOwner(UUID.fromString(reference), owner(telegramUser))
            .map(request -> request.status.name())
            .orElse("Demande introuvable.");
    }

    private String owner(long telegramUser) {
        return links.findByTelegramUser(telegramUser).map(link -> link.owner)
            .orElseThrow(() -> new IllegalArgumentException("Associez votre compte depuis Angular."));
    }
}
