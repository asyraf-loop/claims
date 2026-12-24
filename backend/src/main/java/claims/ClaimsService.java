package claims;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
class ClaimsService {
    private static final int CHART_PAGE_SIZE = 20;
    private static final EnumSet<Claim.Status> OPEN = EnumSet.of(
            Claim.Status.SUBMITTED, Claim.Status.IN_REVIEW, Claim.Status.AWAITING_INFORMATION);

    private final ClaimRepository claims;
    private final Accounts accounts;
    private final ClaimEvidence evidence;
    private final Notifications notifications;
    private final PolicyBook policies;
    private final Payouts payouts;

    ClaimsService(ClaimRepository claims, Accounts accounts, ClaimEvidence evidence, Notifications notifications, PolicyBook policies, Payouts payouts) {
        this.claims = claims;
        this.accounts = accounts;
        this.evidence = evidence;
        this.notifications = notifications;
        this.policies = policies;
        this.payouts = payouts;
    }

    static boolean isOfficer(Authentication user) {
        return user.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_OFFICER"));
    }

    List<ClaimViews.Item> list(Authentication user) {
        boolean staff = isOfficer(user);
        var officers = staff ? accounts.officers(false) : Map.<String, String>of();
        List<Claim> visibleClaims = staff ? claims.findAllByOrderByUpdatedAtDescIdDesc()
                : claims.findByClaimantOrderByUpdatedAtDescIdDesc(user.getName());
        return visibleClaims.stream().map(claim -> ClaimViews.Item.from(claim,
                staff ? label(claim.officer, officers) : publicLabel(claim), staff)).toList();
    }

    ClaimViews.Detail detail(UUID id, Authentication user) {
        return isOfficer(user) ? staffDetail(find(id)) : claimantDetail(owned(id, user.getName()));
    }

    ClaimEvidence.Download downloadEvidence(UUID id, UUID evidenceId, Authentication user) {
        if (isOfficer(user)) {
            find(id);
        } else {
            owned(id, user.getName());
        }
        return evidence.download(id, evidenceId);
    }

    @Transactional
    ClaimViews.Detail file(String claimant, Claim.Type type, LocalDate date, String description,
                           String currency, BigDecimal estimate, String policyNumber, MultipartFile attachment) {
        Claim claim = new Claim(claimant, type, date, description.strip(), currency, estimate);
        policies.apply(claim, policyNumber);
        claim = claims.save(claim);
        if (attachment != null) {
            claims.flush();
            claim.history.getFirst().evidenceId = evidence.store(claim.id, attachment);
        }
        return claimantDetail(claim);
    }

    @Transactional
    ClaimViews.Detail assign(UUID id, String officer) {
        Claim claim = find(id);
        var officers = accounts.officers(false);
        claim.assign(officer, inactiveAssignment(claim, officers));
        return staffDetail(claim, officers);
    }

    @Transactional
    ClaimViews.Detail reassign(UUID id, String admin, String officer) {
        Claim claim = find(id);
        var available = accounts.officers(false);
        if (!available.containsKey(officer)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select an active officer.");
        }
        claim.assignByAdmin(admin, officer);
        return staffDetail(claim, available);
    }

    @Transactional
    ClaimViews.Detail requestInformation(UUID id, String officer, String note) {
        Claim claim = find(id);
        claim.requestInformation(officer, note.strip());
        notifications.add(claim, Claim.EventType.INFORMATION_REQUESTED);
        return staffDetail(claim);
    }

    @Transactional
    ClaimViews.Detail respond(UUID id, String claimant, String note, MultipartFile attachment) {
        Claim claim = owned(id, claimant);
        var entry = claim.respond(claimant, note.strip());
        if (attachment != null) {
            entry.evidenceId = evidence.store(id, attachment);
        }
        return claimantDetail(claim);
    }

    @Transactional
    ClaimViews.Detail decide(UUID id, String officer, boolean settle, BigDecimal amount, String note) {
        Claim claim = find(id);
        claim.decide(officer, settle, amount, note.strip());
        notifications.add(claim, settle ? Claim.EventType.SETTLED : Claim.EventType.REJECTED);
        return staffDetail(claim);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ClaimViews.Summary summary() {
        var counts = new EnumMap<Claim.Status, Long>(Claim.Status.class);
        for (Claim.Status status : Claim.Status.values()) {
            counts.put(status, 0L);
        }
        claims.countByStatus().forEach(row -> counts.put(row.getStatus(), row.getTotal()));
        var officers = accounts.officers(false);
        var workload = claims.countOpenByOfficer(OPEN).stream()
                .map(row -> new ClaimViews.Workload(row.getOfficer(), label(row.getOfficer(), officers), row.getTotal())).toList();
        var exposure = claims.sumOpenExposure(OPEN).stream()
                .map(row -> new ClaimViews.Exposure(row.getCurrency(), row.getAmount())).toList();
        return new ClaimViews.Summary(counts, workload, exposure);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    ClaimViews.ActionQueue needsAction(String officer) {
        var replies = claims.findOpenReplies(officer, Claim.Status.IN_REVIEW, Claim.EventType.INFORMATION_RECEIVED)
                .stream().map(row -> ClaimViews.ActionItem.from(row.getClaim(), row.getRepliedAt())).toList();
        var unassigned = claims.findByStatusAndOfficerIsNullOrderByUpdatedAtAscIdAsc(Claim.Status.SUBMITTED)
                .stream().map(claim -> ClaimViews.ActionItem.from(claim, claim.updatedAt)).toList();
        return new ClaimViews.ActionQueue(replies, unassigned);
    }

    private ClaimViews.Detail staffDetail(Claim claim) {
        return staffDetail(claim, accounts.officers(false));
    }

    private ClaimViews.Detail staffDetail(Claim claim, Map<String, String> officers) {
        return ClaimViews.Detail.from(claim, label(claim.officer, officers), inactiveAssignment(claim, officers),
                accounts.officers(true), true, evidence.metadata(claim.id), policies.coverage(claim), payouts.forClaim(claim, true));
    }

    private ClaimViews.Detail claimantDetail(Claim claim) {
        return ClaimViews.Detail.from(claim, publicLabel(claim), false, Map.of(), false, evidence.metadata(claim.id), policies.coverage(claim), payouts.forClaim(claim, false));
    }

    private static String publicLabel(Claim claim) {
        return claim.officer == null ? null : "Claims officer";
    }

    private static String label(String officer, Map<String, String> officers) {
        return officer == null ? null : officers.getOrDefault(officer, "Former officer");
    }

    private static boolean inactiveAssignment(Claim claim, Map<String, String> officers) {
        return claim.canReassign() && !officers.containsKey(claim.officer);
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
