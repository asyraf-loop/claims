package claims;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ClaimViews {
    private ClaimViews() {}

    record Item(UUID id, Claim.Type type, LocalDate incidentDate, String description, Claim.Status status,
                String currency, BigDecimal estimatedLoss, BigDecimal approvedAmount, String officer,
                Instant updatedAt, String assigneeLabel) {
        static Item from(Claim claim, String assigneeLabel, boolean staff) {
            return new Item(claim.id, claim.type, claim.incidentDate, claim.description, claim.status,
                    claim.currency, claim.estimatedLoss, claim.approvedAmount, staff ? claim.officer : null,
                    claim.updatedAt, assigneeLabel);
        }
    }

    record Event(Instant occurredAt, Claim.EventType eventType, String actor, String note,
                 ClaimEvidence.FileInfo evidence) {}

    record Detail(UUID id, Claim.Type type, LocalDate incidentDate, String description, Claim.Status status,
                  String currency, BigDecimal estimatedLoss, BigDecimal approvedAmount, String officer,
                  Instant updatedAt, String assigneeLabel, boolean reassignmentAvailable, List<Event> history, PolicyBook.Coverage coverage, Payouts.View payout) {
        static Detail from(Claim claim, String assigneeLabel, boolean reassignmentAvailable,
                           Map<String, String> officerLabels, boolean staff,
                           Map<UUID, ClaimEvidence.FileInfo> evidence, PolicyBook.Coverage coverage, Payouts.View payout) {
            var history = claim.history.stream()
                    .map(entry -> new Event(entry.occurredAt, entry.eventType,
                            entry.actor.equals(claim.claimant) ? "Claimant"
                                    : officerLabels.getOrDefault(entry.actor, "Claims officer"), entry.note,
                            entry.evidenceId == null ? null : evidence.get(entry.evidenceId))).toList();
            return new Detail(claim.id, claim.type, claim.incidentDate, claim.description, claim.status,
                    claim.currency, claim.estimatedLoss, claim.approvedAmount, staff ? claim.officer : null, claim.updatedAt,
                    assigneeLabel, reassignmentAvailable, history, coverage, payout);
        }
    }

    record Workload(String officer, String label, long total) {}
    record Exposure(String currency, BigDecimal amount) {}
    record Summary(Map<Claim.Status, Long> byStatus, List<Workload> openWorkload, List<Exposure> outstandingExposure) {}
    record ActionItem(UUID id, Claim.Type type, LocalDate incidentDate, String description, Instant waitingSince) {
        static ActionItem from(Claim claim, Instant waitingSince) {
            return new ActionItem(claim.id, claim.type, claim.incidentDate, claim.description, waitingSince);
        }
    }
    record ActionQueue(List<ActionItem> replies, List<ActionItem> unassigned) {}
    record Estimate(UUID id, Claim.Type type, LocalDate incidentDate, Claim.Status status, BigDecimal amount) {}
    record EstimateChart(long total, BigDecimal minimum, BigDecimal maximum, int page, int pageSize,
                         List<Estimate> claims) {}
}
