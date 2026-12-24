package claims;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
class PolicyBook {
    record Policy(UUID id, String number, Claim.Type type, LocalDate startsOn, LocalDate endsOn, String currency,
                  BigDecimal limit, BigDecimal deductible) {}
    record Coverage(String policyNumber, String currency, BigDecimal limit, BigDecimal deductible, BigDecimal maximumPayable,
                    String finding) {}

    private final JdbcClient jdbc;

    PolicyBook(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Policy> list(String claimant) {
        return jdbc.sql("select * from policies where claimant = :owner order by policy_number")
                .param("owner", claimant).query(PolicyBook::read).list();
    }

    Policy create(String number, String claimantEmail, Claim.Type type, LocalDate starts, LocalDate ends,
                  String currency, BigDecimal limit, BigDecimal deductible) {
        if (ends.isBefore(starts) || deductible.compareTo(limit) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the coverage dates, limit and deductible.");
        }
        String owner = jdbc.sql("""
                select account_id from claim_accounts where email = :email and role = 'CLAIMANT' and enabled = true
                """).param("email", claimantEmail.strip().toLowerCase(Locale.ROOT)).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Active claimant not found."));
        UUID id = UUID.randomUUID();
        String canonical = normalize(number);
        try {
            jdbc.sql("""
                    insert into policies (id, policy_number, claimant, type, starts_on, ends_on, currency, limit_amount, deductible)
                    values (:id, :number, :owner, :type, :starts, :ends, :currency, :limit, :deductible)
                    """).param("id", id).param("number", canonical).param("owner", owner).param("type", type.name())
                    .param("starts", starts).param("ends", ends).param("currency", currency)
                    .param("limit", limit).param("deductible", deductible).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That policy number is already in use.");
        }
        return new Policy(id, canonical, type, starts, ends, currency, limit, deductible);
    }

    void apply(Claim claim, String number) {
        if (number == null || number.isBlank()) return;
        var policy = jdbc.sql("select * from policies where policy_number = :number and claimant = :owner")
                .param("number", normalize(number)).param("owner", claim.claimant).query(PolicyBook::read).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Policy not found."));
        claim.policyId = policy.id;
        claim.maximumPayable = BigDecimal.ZERO;
        if (claim.incidentDate.isBefore(policy.startsOn) || claim.incidentDate.isAfter(policy.endsOn)) {
            claim.coverageFinding = "Incident falls outside the coverage period.";
        } else if (claim.type != policy.type || !claim.currency.equals(policy.currency)) {
            claim.coverageFinding = "Claim type or currency does not match the policy.";
        } else {
            claim.maximumPayable = claim.estimatedLoss.subtract(policy.deductible).max(BigDecimal.ZERO).min(policy.limit);
            claim.coverageFinding = claim.maximumPayable.signum() == 0
                    ? "The estimate does not exceed the deductible." : "Date, type and currency match the policy.";
        }
    }

    Coverage coverage(Claim claim) {
        if (claim.policyId == null) return null;
        var policy = jdbc.sql("select * from policies where id = :id").param("id", claim.policyId)
                .query(PolicyBook::read).single();
        return new Coverage(policy.number, policy.currency, policy.limit, policy.deductible,
                claim.maximumPayable, claim.coverageFinding);
    }

    private static Policy read(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Policy(row.getObject("id", UUID.class), row.getString("policy_number"),
                Claim.Type.valueOf(row.getString("type")), row.getObject("starts_on", LocalDate.class),
                row.getObject("ends_on", LocalDate.class), row.getString("currency"),
                row.getBigDecimal("limit_amount"), row.getBigDecimal("deductible"));
    }

    private static String normalize(String number) {
        return number.strip().toUpperCase(Locale.ROOT);
    }
}
