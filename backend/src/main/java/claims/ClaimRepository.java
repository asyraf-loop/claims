package claims;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ClaimRepository extends JpaRepository<Claim, UUID> {
    List<Claim> findAllByOrderByUpdatedAtDescIdDesc();
    List<Claim> findByClaimantOrderByUpdatedAtDescIdDesc(String claimant);
    Optional<Claim> findByIdAndClaimant(UUID id, String claimant);
    List<Claim> findByStatusAndOfficerIsNullOrderByUpdatedAtAscIdAsc(Claim.Status status);
    List<Claim> findByCurrencyAndIncidentDateBetweenOrderByIncidentDateDescIdDesc(
            String currency, LocalDate from, LocalDate through, Pageable page);

    interface ClaimReply {
        Claim getClaim();
        Instant getRepliedAt();
    }

    @Query("""
            select c as claim, max(event.occurredAt) as repliedAt
            from Claim c join c.history event
            where c.officer = :officer and c.status = :status and event.eventType = :replyEvent
            group by c
            order by max(event.occurredAt), c.id
            """)
    List<ClaimReply> findOpenReplies(String officer, Claim.Status status, Claim.EventType replyEvent);

    interface AmountRange {
        long getTotal();
        BigDecimal getMinimum();
        BigDecimal getMaximum();
    }

    @Query("""
            select count(c) as total, min(c.estimatedLoss) as minimum, max(c.estimatedLoss) as maximum
            from Claim c where c.currency = :currency and c.incidentDate between :from and :through
            """)
    AmountRange estimateRange(String currency, LocalDate from, LocalDate through);

    interface StatusCount {
        Claim.Status getStatus();
        long getTotal();
    }

    interface OfficerCount {
        String getOfficer();
        long getTotal();
    }

    interface Exposure {
        String getCurrency();
        BigDecimal getAmount();
    }

    @Query("select c.status as status, count(c) as total from Claim c group by c.status")
    List<StatusCount> countByStatus();

    @Query("""
            select c.officer as officer, count(c) as total from Claim c
            where c.status in :openStatuses group by c.officer order by c.officer
            """)
    List<OfficerCount> countOpenByOfficer(Collection<Claim.Status> openStatuses);

    @Query("""
            select c.currency as currency, sum(c.estimatedLoss) as amount from Claim c
            where c.status in :openStatuses group by c.currency order by c.currency
            """)
    List<Exposure> sumOpenExposure(Collection<Claim.Status> openStatuses);
}
