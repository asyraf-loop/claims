package claims;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "claims")
public class Claim {
    enum Type { MOTOR, PROPERTY }
    public enum Status { SUBMITTED, IN_REVIEW, AWAITING_INFORMATION, SETTLED, REJECTED }
    enum EventType { SUBMITTED, ASSIGNED, INFORMATION_REQUESTED, INFORMATION_RECEIVED, SETTLED, REJECTED }

    @Id UUID id;
    @Version long version;
    String claimant;
    String officer;
    @Enumerated(EnumType.STRING) Type type;
    LocalDate incidentDate;
    String description;
    String currency;
    BigDecimal estimatedLoss;
    BigDecimal approvedAmount;
    UUID policyId;
    String coverageFinding;
    BigDecimal maximumPayable;
    @Enumerated(EnumType.STRING) Status status;
    Instant updatedAt;

    @ElementCollection
    @CollectionTable(name = "claim_history", joinColumns = @JoinColumn(name = "claim_id"))
    @OrderColumn(name = "entry_index")
    List<HistoryEntry> history = new ArrayList<>();

    protected Claim() {}

    Claim(String claimant, Type type, LocalDate incidentDate, String description, String currency,
          BigDecimal estimatedLoss) {
        id = UUID.randomUUID();
        this.claimant = claimant;
        this.type = type;
        this.incidentDate = incidentDate;
        this.description = description;
        this.currency = currency;
        this.estimatedLoss = estimatedLoss;
        status = Status.SUBMITTED;
        record(EventType.SUBMITTED, claimant, null);
    }

    void assign(String actor, boolean previousOfficerInactive) {
        if (!previousOfficerInactive || !canReassign()) {
            requireStatus(Status.SUBMITTED);
            status = Status.IN_REVIEW;
        }
        officer = actor;
        record(EventType.ASSIGNED, actor, null);
    }

    void assignByAdmin(String admin, String assignee) {
        if (status == Status.SUBMITTED) {
            status = Status.IN_REVIEW;
        } else if (!canReassign()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only open claims can be reassigned.");
        }
        if (Objects.equals(officer, assignee)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The claim is already assigned to that officer.");
        }
        officer = assignee;
        record(EventType.ASSIGNED, admin, "Assigned by staff administration.");
    }

    boolean canReassign() {
        return officer != null && (status == Status.IN_REVIEW || status == Status.AWAITING_INFORMATION);
    }

    void requestInformation(String actor, String note) {
        requireAssignedOfficer(actor);
        requireStatus(Status.IN_REVIEW);
        status = Status.AWAITING_INFORMATION;
        record(EventType.INFORMATION_REQUESTED, actor, note);
    }

    HistoryEntry respond(String actor, String note) {
        requireStatus(Status.AWAITING_INFORMATION);
        status = Status.IN_REVIEW;
        return record(EventType.INFORMATION_RECEIVED, actor, note);
    }

    void decide(String actor, boolean settle, BigDecimal amount, String note) {
        requireAssignedOfficer(actor);
        requireStatus(Status.IN_REVIEW);
        if (settle != (amount != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A settlement requires an approved amount. Rejections cannot include one.");
        }
        if (settle && maximumPayable != null && amount.compareTo(maximumPayable) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The approved amount exceeds the policy assessment.");
        }
        approvedAmount = amount;
        status = settle ? Status.SETTLED : Status.REJECTED;
        record(settle ? EventType.SETTLED : EventType.REJECTED, actor, note);
    }

    private void requireAssignedOfficer(String actor) {
        if (!Objects.equals(officer, actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the assigned officer can update this claim.");
        }
    }

    private void requireStatus(Status expected) {
        if (status != expected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This action requires " + expected + ". The claim is " + status + ".");
        }
    }

    private HistoryEntry record(EventType eventType, String actor, String note) {
        updatedAt = Instant.now();
        var entry = new HistoryEntry(updatedAt, eventType, actor, note);
        history.add(entry);
        return entry;
    }

    @Embeddable
    static class HistoryEntry {
        Instant occurredAt;
        @Enumerated(EnumType.STRING)
        @Column(name = "event_type")
        EventType eventType;
        String actor;
        String note;
        UUID evidenceId;

        protected HistoryEntry() {}

        HistoryEntry(Instant occurredAt, EventType eventType, String actor, String note) {
            this.occurredAt = occurredAt;
            this.eventType = eventType;
            this.actor = actor;
            this.note = note;
        }
    }
}
