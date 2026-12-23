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
                Instant updatedAt) {
        static Item from(Claim claim) {
            return new Item(claim.id, claim.type, claim.incidentDate, claim.description, claim.status,
                    claim.currency, claim.estimatedLoss, claim.approvedAmount, claim.officer, claim.updatedAt);
        }
    }

    record Event(Instant occurredAt, Claim.EventType eventType, String actor, String note) {}

    record Detail(UUID id, Claim.Type type, LocalDate incidentDate, String description, Claim.Status status,
                  String currency, BigDecimal estimatedLoss, BigDecimal approvedAmount, String officer,
                  Instant updatedAt, List<Event> history) {
        static Detail from(Claim claim) {
            var history = claim.history.stream()
                    .map(entry -> new Event(entry.occurredAt, entry.eventType,
                            entry.actor.equals(claim.claimant) ? "Claimant" : entry.actor, entry.note)).toList();
            return new Detail(claim.id, claim.type, claim.incidentDate, claim.description, claim.status,
                    claim.currency, claim.estimatedLoss, claim.approvedAmount, claim.officer, claim.updatedAt, history);
        }
    }

    record Workload(String officer, long total) {}
    record Exposure(String currency, BigDecimal amount) {}
    record Summary(Map<Claim.Status, Long> byStatus, List<Workload> openWorkload, List<Exposure> outstandingExposure) {}
    record Estimate(UUID id, Claim.Type type, LocalDate incidentDate, Claim.Status status, BigDecimal amount) {}
    record EstimateChart(long total, BigDecimal minimum, BigDecimal maximum, int page, int pageSize,
                         List<Estimate> claims) {}
}
