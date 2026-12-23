package claims;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class ClaimsService {
    private static final int CHART_PAGE_SIZE = 20;
    private static final EnumSet<Claim.Status> OPEN = EnumSet.of(
            Claim.Status.SUBMITTED, Claim.Status.IN_REVIEW, Claim.Status.AWAITING_INFORMATION);

    private final ClaimRepository claims;

    ClaimsService(ClaimRepository claims) {
        this.claims = claims;
    }

    static boolean isOfficer(Authentication user) {
        return user.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_OFFICER"));
    }

    List<ClaimViews.Item> list(Authentication user) {
        List<Claim> visibleClaims = isOfficer(user) ? claims.findAllByOrderByUpdatedAtDescIdDesc()
                : claims.findByClaimantOrderByUpdatedAtDescIdDesc(user.getName());
        return visibleClaims.stream().map(ClaimViews.Item::from).toList();
    }

    ClaimViews.Detail detail(UUID id, Authentication user) {
        return ClaimViews.Detail.from(isOfficer(user) ? find(id) : owned(id, user.getName()));
    }

    @Transactional
    ClaimViews.Detail file(String claimant, Claim.Type type, LocalDate date, String description,
                           String currency, BigDecimal estimate) {
        return ClaimViews.Detail.from(claims.save(new Claim(claimant, type, date, description.strip(), currency, estimate)));
    }

    @Transactional
    ClaimViews.Detail assign(UUID id, String officer) {
        Claim claim = find(id);
        claim.assign(officer);
        return ClaimViews.Detail.from(claim);
    }

    @Transactional
    ClaimViews.Detail requestInformation(UUID id, String officer, String note) {
        Claim claim = find(id);
        claim.requestInformation(officer, note.strip());
        return ClaimViews.Detail.from(claim);
    }

    @Transactional
    ClaimViews.Detail respond(UUID id, String claimant, String note) {
        Claim claim = owned(id, claimant);
        claim.respond(claimant, note.strip());
        return ClaimViews.Detail.from(claim);
    }

    @Transactional
    ClaimViews.Detail decide(UUID id, String officer, boolean settle, BigDecimal amount, String note) {
        Claim claim = find(id);
        claim.decide(officer, settle, amount, note.strip());
        return ClaimViews.Detail.from(claim);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ClaimViews.Summary summary() {
        var counts = new EnumMap<Claim.Status, Long>(Claim.Status.class);
        for (Claim.Status status : Claim.Status.values()) {
            counts.put(status, 0L);
        }
        claims.countByStatus().forEach(row -> counts.put(row.getStatus(), row.getTotal()));
        var workload = claims.countOpenByOfficer(OPEN).stream()
                .map(row -> new ClaimViews.Workload(row.getOfficer(), row.getTotal())).toList();
        var exposure = claims.sumOpenExposure(OPEN).stream()
                .map(row -> new ClaimViews.Exposure(row.getCurrency(), row.getAmount())).toList();
        return new ClaimViews.Summary(counts, workload, exposure);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ClaimViews.EstimateChart estimates(String currency, LocalDate from, LocalDate through, int page) {
        var range = claims.estimateRange(currency, from, through);
        var rows = claims.findByCurrencyAndIncidentDateBetweenOrderByIncidentDateDescIdDesc(
                currency, from, through, PageRequest.of(page, CHART_PAGE_SIZE)).stream()
                .map(claim -> new ClaimViews.Estimate(claim.id, claim.type, claim.incidentDate, claim.status,
                        claim.estimatedLoss))
                .toList();
        return new ClaimViews.EstimateChart(range.getTotal(), range.getMinimum(), range.getMaximum(),
                page, CHART_PAGE_SIZE, rows);
    }

    private Claim find(UUID id) {
        return claims.findById(id).orElseThrow(ClaimsService::missing);
    }

    private Claim owned(UUID id, String claimant) {
        return claims.findByIdAndClaimant(id, claimant).orElseThrow(ClaimsService::missing);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found.");
    }
}
