package claims;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ClaimRepository extends JpaRepository<Claim, UUID> {
    List<Claim> findAllByOrderByUpdatedAtDescIdDesc();
    List<Claim> findByClaimantOrderByUpdatedAtDescIdDesc(String claimant);
    Optional<Claim> findByIdAndClaimant(UUID id, String claimant);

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
