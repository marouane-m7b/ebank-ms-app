package net.mahboub.credit;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CreditRepository extends JpaRepository<CreditRequest, UUID> {
    List<CreditRequest> findByOwnerOrderBySubmittedAtDesc(String owner);
    Optional<CreditRequest> findByReferenceAndOwner(UUID reference, String owner);
    List<CreditRequest> findBySubmittedAtGreaterThanEqualAndSubmittedAtLessThanOrderBySubmittedAtDesc(
        Instant from, Instant to);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CreditRequest r where r.reference = :reference")
    Optional<CreditRequest> lockByReference(UUID reference);
}
