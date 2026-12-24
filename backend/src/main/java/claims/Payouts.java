package claims;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

@Service
class Payouts {
    record View(LocalDate paidOn, String externalReference, String sandboxStatus, String sandboxReference,
                boolean sandboxAvailable) {}
    private record Settlement(BigDecimal amount, String currency, String status) {}
    private record Record(BigDecimal amount, String currency, String destination, String reference,
                          LocalDate paidOn, Instant created) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final StripeSandbox stripe;

    Payouts(JdbcClient jdbc, TransactionTemplate transactions, StripeSandbox stripe) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.stripe = stripe;
    }

    View forClaim(Claim claim, boolean staff) {
        return claim.status == Claim.Status.SETTLED ? view(claim.id, staff) : null;
    }

    View recordExternal(UUID id, String admin, BigDecimal amount, LocalDate date, String suppliedReference) {
        String reference = suppliedReference.strip();
        try {
            transactions.executeWithoutResult(transaction -> {
                var settlement = lockSettlement(id);
                if (settlement.amount.compareTo(amount) != 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The payment amount must match the settlement.");
                }
                var previous = read(id, "EXTERNAL");
                if (previous.isPresent()) {
                    if (reference.equals(previous.get().reference) && date.equals(previous.get().paidOn)) return;
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "An external payment has already been recorded.");
                }
                insert(id, "EXTERNAL", settlement, admin, date, null, reference);
            });
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That payment reference is already in use.");
        }
        return view(id, true);
    }

    View sandbox(UUID id, String admin, String destination) {
        if (!stripe.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Stripe sandbox is not configured.");
        }
        Record pending = transactions.execute(transaction -> {
            var settlement = lockSettlement(id);
            var previous = read(id, "SANDBOX");
            if (previous.isPresent()) {
                var current = previous.get();
                if (!destination.equals(current.destination)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Retry with the original sandbox destination.");
                }
                if (current.reference == null && current.created.isBefore(Instant.now().minus(23, ChronoUnit.HOURS))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Check this older transfer in the Stripe sandbox before retrying.");
                }
                return current;
            }
            insert(id, "SANDBOX", settlement, admin, null, destination, null);
            return read(id, "SANDBOX").orElseThrow();
        });
        if (pending.reference == null) {
            String reference = stripe.transfer(id, destination, pending.amount, pending.currency);
            jdbc.sql("""
                    update claim_payouts set reference = :reference
                    where claim_id = :id and method = 'SANDBOX' and reference is null
                    """).param("reference", reference).param("id", id).update();
        }
        return view(id, true);
    }

    private Settlement lockSettlement(UUID id) {
        var settlement = jdbc.sql("select approved_amount, currency, status from claims where id = :id for update")
                .param("id", id).query((row, index) -> new Settlement(row.getBigDecimal("approved_amount"),
                        row.getString("currency"), row.getString("status"))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found."));
        if (!"SETTLED".equals(settlement.status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Settle the claim before recording a payout.");
        }
        return settlement;
    }

    private View view(UUID id, boolean staff) {
        Record external = read(id, "EXTERNAL").orElse(null);
        Record sandbox = staff ? read(id, "SANDBOX").orElse(null) : null;
        return new View(external == null ? null : external.paidOn, staff && external != null ? external.reference : null,
                sandbox == null ? null : sandbox.reference == null ? "PENDING" : "TEST_TRANSFERRED",
                sandbox == null ? null : sandbox.reference, staff && stripe.available());
    }

    private Optional<Record> read(UUID id, String method) {
        return jdbc.sql("""
                select amount, currency, destination, reference, paid_on, created_at
                from claim_payouts where claim_id = :id and method = :method
                """).param("id", id).param("method", method).query((row, index) -> new Record(
                row.getBigDecimal("amount"), row.getString("currency"), row.getString("destination"),
                row.getString("reference"), row.getObject("paid_on", LocalDate.class),
                row.getObject("created_at", OffsetDateTime.class).toInstant())).optional();
    }

    private void insert(UUID id, String method, Settlement settlement, String actor,
                        LocalDate date, String destination, String reference) {
        jdbc.sql("""
                insert into claim_payouts (claim_id, method, amount, currency, recorded_by, paid_on, destination, reference)
                values (:id, :method, :amount, :currency, :actor, :paid, :destination, :reference)
                """).param("id", id).param("method", method).param("amount", settlement.amount).param("currency", settlement.currency)
                .param("actor", actor).param("paid", date).param("destination", destination).param("reference", reference).update();
    }
}
