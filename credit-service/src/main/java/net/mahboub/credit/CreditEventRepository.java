package net.mahboub.credit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface CreditEventRepository extends JpaRepository<CreditEvent, UUID> {
    List<CreditEvent> findFirst50ByOrderByOccurredAtAscIdAsc();
}
