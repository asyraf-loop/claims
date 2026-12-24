package claims;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
class TeamReporting {
    record Report(int filed, int assigned, int decided, Double averageAssignmentHours, Double averageDecisionHours,
                  int underTwoDays, int twoToSixDays, int sevenDaysOrMore) {}
    private record Milestones(Instant filed, Instant assigned, Instant decided, String status) {}

    private final JdbcClient jdbc;

    TeamReporting(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Report report(LocalDate from, LocalDate through) {
        Instant now = Instant.now();
        LocalDate first = from == null ? LocalDate.of(1, 1, 1) : from;
        LocalDate last = through == null ? LocalDate.ofInstant(now, ZoneOffset.UTC) : through;
        if (last.isBefore(first) || last.getYear() > 9999 || first.getYear() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid filing date range.");
        }

        var rows = jdbc.sql("""
                select submitted.occurred_at as filed, c.status,
                       min(case when event.event_type = 'ASSIGNED' then event.occurred_at end) as assigned,
                       min(case when event.event_type in ('SETTLED', 'REJECTED') then event.occurred_at end) as decided
                from claims c join claim_history submitted on submitted.claim_id = c.id and submitted.entry_index = 0
                join claim_history event on event.claim_id = c.id
                where submitted.occurred_at >= :first and submitted.occurred_at < :end
                group by c.id, submitted.occurred_at, c.status
                """).param("first", first.atStartOfDay().atOffset(ZoneOffset.UTC))
                .param("end", last.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC))
                .query((row, index) -> new Milestones(
                        row.getObject("filed", OffsetDateTime.class).toInstant(),
                        asInstant(row.getObject("assigned", OffsetDateTime.class)),
                        asInstant(row.getObject("decided", OffsetDateTime.class)), row.getString("status"))).list();

        long assignmentSeconds = 0, decisionSeconds = 0;
        int assigned = 0, decided = 0, underTwo = 0, twoToSix = 0, sevenPlus = 0;
        for (Milestones row : rows) {
            if (row.assigned != null) {
                assigned++;
                assignmentSeconds += Duration.between(row.filed, row.assigned).toSeconds();
            }
            if (row.decided != null) {
                decided++;
                decisionSeconds += Duration.between(row.filed, row.decided).toSeconds();
            }
            if (!"SETTLED".equals(row.status) && !"REJECTED".equals(row.status)) {
                long days = Duration.between(row.filed, now).toDays();
                if (days < 2) underTwo++;
                else if (days < 7) twoToSix++;
                else sevenPlus++;
            }
        }
        return new Report(rows.size(), assigned, decided, average(assignmentSeconds, assigned), average(decisionSeconds, decided),
                underTwo, twoToSix, sevenPlus);
    }

    private static Instant asInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static Double average(long seconds, int count) {
        return count == 0 ? null : seconds / (3600.0 * count);
    }
}
