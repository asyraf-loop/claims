package claims;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
class Notifications {
    record Item(UUID id, UUID claimId, String eventType, Instant createdAt, boolean read) {}

    private final JdbcClient jdbc;

    Notifications(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void add(Claim claim, Claim.EventType type) {
        jdbc.sql("""
                insert into claim_notifications (id, claim_id, event_type, created_at)
                values (:id, :claim, :type, :created)
                """).param("id", UUID.randomUUID()).param("claim", claim.id).param("type", type.name())
                .param("created", claim.updatedAt.atOffset(ZoneOffset.UTC)).update();
    }

    List<Item> list(String claimant) {
        return jdbc.sql("""
                select n.id, n.claim_id, n.event_type, n.created_at, n.read_at is not null as is_read
                from claim_notifications n join claims c on c.id = n.claim_id
                where c.claimant = :claimant order by n.created_at desc, n.id desc
                """).param("claimant", claimant).query((row, index) -> new Item(
                row.getObject("id", UUID.class), row.getObject("claim_id", UUID.class),
                row.getString("event_type"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getBoolean("is_read"))).list();
    }

    void markRead(UUID id, String claimant) {
        int matched = jdbc.sql("""
                update claim_notifications n set read_at = coalesce(read_at, current_timestamp)
                where n.id = :id and exists (
                    select 1 from claims c where c.id = n.claim_id and c.claimant = :claimant
                )
                """).param("id", id).param("claimant", claimant).update();
        if (matched == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found.");
    }
}
