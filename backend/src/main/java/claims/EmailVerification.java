package claims;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
class EmailVerification {
    private final JdbcClient jdbc;
    private final AccountMail mail;
    private final Accounts accounts;
    private final boolean required;

    EmailVerification(JdbcClient jdbc, AccountMail mail, Accounts accounts,
                      @Value("${claims.require-verified-email:false}") boolean required) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.accounts = accounts;
        this.required = required;
        if (required && !available()) throw new IllegalArgumentException("Email verification requires SMTP and a from address.");
    }

    boolean available() { return mail.available(); }
    boolean required() { return required; }

    boolean verified(String account) {
        return jdbc.sql("select email_verified_at is not null from claim_accounts where account_id = :id")
                .param("id", account).query(Boolean.class).optional().orElse(false);
    }

    @Transactional
    void send(String account) {
        if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Verification email is not configured.");
        if (verified(account)) return;
        String token = accounts.recoveryCode();
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        int changed = jdbc.sql("""
                update claim_accounts set verification_hash = :hash, verification_expires_at = :expires,
                    verification_sent_at = :sent
                where account_id = :id and enabled = true and email_verified_at is null
                  and (verification_sent_at is null or verification_sent_at <= :cutoff)
                """).param("hash", Accounts.digest(token)).param("expires", now.plusMinutes(30))
                .param("sent", now).param("cutoff", now.minusMinutes(1)).param("id", account).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Wait one minute before requesting another code.");
        try {
            mail.send(accounts.emailFor(account), "Verify your Claims Desk email",
                    "Enter this verification code in Claims Desk within 30 minutes:\n\n" + token
                            + "\n\nIf you did not request a code, ignore this message.");
        } catch (MailException failed) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Verification email could not be delivered.");
        }
    }

    void verify(String account, String code) {
        int changed = jdbc.sql("""
                update claim_accounts set email_verified_at = current_timestamp, verification_hash = null,
                    verification_expires_at = null
                where account_id = :id and enabled = true and email_verified_at is null
                  and verification_hash = :hash and verification_expires_at > current_timestamp
                """).param("id", account).param("hash", Accounts.digest(code)).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The verification code is invalid or expired.");
    }
}
