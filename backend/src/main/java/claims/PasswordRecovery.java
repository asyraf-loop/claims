package claims;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

@Service
@EnableAsync
class PasswordRecovery {
    private static final Logger log = LoggerFactory.getLogger(PasswordRecovery.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final int PIN_MINUTES = 10;
    private final JdbcClient jdbc;
    private final AccountMail mail;
    private final Accounts accounts;
    private final PasswordEncoder passwords;
    private final String unusedPinHash;
    private final SecureRandom random = new SecureRandom();

    PasswordRecovery(JdbcClient jdbc, AccountMail mail, Accounts accounts, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.accounts = accounts;
        this.passwords = passwords;
        this.unusedPinHash = passwords.encode(accounts.recoveryCode());
    }

    @Bean
    static ThreadPoolTaskExecutor passwordResetMail() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("password-reset-mail-");
        return executor;
    }

    boolean available() { return mail.available(); }

    @Async("passwordResetMail")
    public void sendPin(String email) {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        String pin = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        // PINs use a salted password hash because they have a small search space.
        int changed = jdbc.sql("""
                update claim_accounts
                set password_reset_pin_hash = :pin, password_reset_expires_at = :expiry,
                    password_reset_requested_at = :now, password_reset_attempts = 0
                where email = :email and enabled = true and activation_expires_at is null
                  and (password_reset_requested_at is null or password_reset_requested_at <= :cutoff)
                """).param("pin", passwords.encode(pin)).param("expiry", now.plusMinutes(PIN_MINUTES))
                .param("now", now).param("cutoff", now.minusMinutes(1)).param("email", email).update();
        if (changed == 0) return;
        try {
            mail.send(email, "Your Claims Desk password reset PIN",
                    String.format(Locale.ROOT, """
                            Enter this six-digit PIN in Claims Desk within %d minutes:

                            %s

                            If you did not request a password reset, you can ignore this email.
                            """, PIN_MINUTES, pin));
        } catch (MailException failed) {
            log.warn("Password reset PIN delivery failed");
        }
    }

    @Transactional
    public String verifyPin(String email, String pin) {
        String hash = jdbc.sql("""
                select password_reset_pin_hash from claim_accounts
                where email = :email and enabled = true and activation_expires_at is null
                  and password_reset_pin_hash is not null and password_reset_expires_at > current_timestamp
                  and password_reset_attempts < :attempts
                for update
                """).param("email", email).param("attempts", MAX_ATTEMPTS).query(String.class).optional().orElse(null);
        boolean matches = passwords.matches(pin, hash == null ? unusedPinHash : hash);
        if (hash == null) return null;
        if (!matches) {
            jdbc.sql("""
                    update claim_accounts set password_reset_attempts = password_reset_attempts + 1
                    where email = :email
                    """).param("email", email).update();
            return null;
        }
        String grant = accounts.recoveryCode();
        jdbc.sql("""
                update claim_accounts
                set password_reset_pin_hash = null, password_reset_expires_at = null,
                    password_reset_grant_hash = :grant, password_reset_grant_expires_at = :expiry
                where email = :email
                """).param("grant", Accounts.digest(grant))
                .param("expiry", OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(PIN_MINUTES))
                .param("email", email).update();
        return grant;
    }
}
