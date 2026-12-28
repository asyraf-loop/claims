package claims;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class Accounts implements UserDetailsService {
    static final int MIN_PASSWORD_LENGTH = 8;
    private static final String CHANGE_PASSWORD = """
            update claim_accounts
            set password_hash = :password, recovery_hash = :replacement, activation_expires_at = null,
                credential_version = credential_version + 1, password_reset_pin_hash = null,
                password_reset_grant_hash = null, password_reset_grant_expires_at = null,
                password_reset_expires_at = null, password_reset_attempts = 0
            where email = :email and enabled = true
            """;
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final SecureRandom randomness = new SecureRandom();

    Accounts(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    @Override
    public AccountUser loadUserByUsername(String email) {
        return jdbc.sql("""
                select account_id, password_hash, role, credential_version, enabled, staff_admin from claim_accounts
                where email = :email
                """).param("email", normalize(email))
                .query((row, index) -> new AccountUser(row.getString("account_id"), row.getString("password_hash"),
                        row.getString("role"), row.getLong("credential_version"), row.getBoolean("enabled"), row.getBoolean("staff_admin")))
                .optional().orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }

    boolean isCurrent(AccountUser principal) {
        return jdbc.sql("select credential_version from claim_accounts where account_id = :name and enabled = true")
                .param("name", principal.getUsername()).query(Long.class).optional()
                .filter(version -> version == principal.credentialVersion).isPresent();
    }

    String register(String email, String password) {
        return createAccount(email, newPasswordHash(password), "CLAIMANT", null, null);
    }

    String provisionOfficer(String email) {
        return provisionOfficer(email, null);
    }

    String provisionOfficer(String email, String team) {
        return createAccount(email, passwords.encode(recoveryCode()), "OFFICER",
                OffsetDateTime.now(ZoneOffset.UTC).plusDays(1), team);
    }

    String provisionOfficerWithPassword(String email, String password) {
        String hash = newPasswordHash(password);
        String recovery = recoveryCode();
        int updated = passwordUpdate(email, hash, recovery, " and role = 'OFFICER' and activation_expires_at is not null")
                .update();
        return updated == 1 ? recovery : createAccount(email, hash, "OFFICER", null, null);
    }

    private String createAccount(String email, String passwordHash, String role, OffsetDateTime expiry, String team) {
        String code = recoveryCode();
        try {
            jdbc.sql("""
                    insert into claim_accounts
                        (account_id, email, password_hash, role, recovery_hash, activation_expires_at, team)
                    values (:name, :email, :hash, :role, :recovery, :expiry, :team)
                    """).param("name", UUID.randomUUID().toString()).param("email", normalize(email))
                    .param("hash", passwordHash).param("role", role).param("recovery", digest(code))
                    .param("expiry", expiry).param("team", cleanTeam(team)).update();
        } catch (DuplicateKeyException duplicate) {
            throw emailInUse();
        }
        return code;
    }

    boolean matchesPassword(String account, String password) {
        String hash = jdbc.sql("select password_hash from claim_accounts where account_id = :id and enabled = true")
                .param("id", account).query(String.class).optional().orElse(null);
        return hash != null && passwords.matches(checkPassword(password), hash);
    }

    String emailFor(String accountId) {
        return jdbc.sql("select email from claim_accounts where account_id = :accountId")
                .param("accountId", accountId).query(String.class).single();
    }

    Map<String, String> officers(boolean includeInactive) {
        return jdbc.sql("""
                select account_id, coalesce(email, account_id) as label
                from claim_accounts where role = 'OFFICER' and ((enabled = true and activation_expires_at is null) or :includeInactive = true)
                """).param("includeInactive", includeInactive)
                .query((row, index) -> Map.entry(row.getString("account_id"), row.getString("label")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    record Officer(String id, String email, String team, boolean enabled, boolean staffAdmin, boolean activationPending) {}

    List<Officer> roster() {
        return jdbc.sql("""
                select account_id, email, team, enabled, staff_admin, activation_expires_at is not null as pending
                from claim_accounts where role = 'OFFICER' order by enabled desc, email
                """).query((row, index) -> new Officer(row.getString("account_id"), row.getString("email"),
                row.getString("team"), row.getBoolean("enabled"), row.getBoolean("staff_admin"), row.getBoolean("pending"))).list();
    }

    void grantStaffAdmin(String email) {
        int count = jdbc.sql("""
                update claim_accounts set staff_admin = true, credential_version = credential_version + 1
                where email = :email and role = 'OFFICER' and enabled = true
                """).param("email", normalize(email)).update();
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active officer account not found.");
    }

    void setTeam(String id, String team) {
        int count = jdbc.sql("update claim_accounts set team = :team where account_id = :id and role = 'OFFICER'")
                .param("id", id).param("team", cleanTeam(team)).update();
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Officer not found.");
    }

    void disableOfficer(String id) {
        int count = jdbc.sql("""
                update claim_accounts set enabled = false, credential_version = credential_version + 1,
                    recovery_hash = null, activation_expires_at = null
                where account_id = :id and role = 'OFFICER' and staff_admin = false and enabled = true
                """).param("id", id).update();
        if (count == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "This officer cannot be deactivated.");
    }

    private static String cleanTeam(String team) {
        return team == null || team.isBlank() ? null : team.strip();
    }

    String reset(String email, String oldCode, String newPassword) {
        return changePassword(email, newPassword, oldCode, """
                and recovery_hash = :proof
                and (activation_expires_at is null or activation_expires_at > current_timestamp)
                """, "The email address or recovery code is invalid.");
    }

    String resetWithGrant(String email, String grant, String newPassword) {
        return changePassword(email, newPassword, grant, """
                and activation_expires_at is null and password_reset_grant_hash = :proof
                and password_reset_grant_expires_at > current_timestamp
                """, "This password reset has expired. Request a new PIN.");
    }

    private String changePassword(String email, String newPassword, String proof, String condition, String error) {
        String replacement = recoveryCode();
        int changed = passwordUpdate(email, newPasswordHash(newPassword), replacement, condition)
                .param("proof", digest(proof)).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error);
        }
        return replacement;
    }

    private JdbcClient.StatementSpec passwordUpdate(String email, String passwordHash, String replacement, String condition) {
        return jdbc.sql(CHANGE_PASSWORD + condition)
                .param("password", passwordHash)
                .param("replacement", digest(replacement))
                .param("email", normalize(email));
    }

    private static ResponseStatusException emailInUse() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "That email address is already in use.");
    }

    static String normalize(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    private static String checkPassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password of at most 72 UTF-8 bytes.");
        }
        return password;
    }

    private String newPasswordHash(String password) {
        if (password.isBlank() || password.codePointCount(0, password.length()) < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use at least 8 characters for your password.");
        }
        return passwords.encode(checkPassword(password));
    }

    String recoveryCode() {
        byte[] bytes = new byte[32];
        randomness.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String digest(String code) {
        try {
            byte[] hashed = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    static final class AccountUser extends User {
        private final long credentialVersion;

        AccountUser(String name, String password, String role, long credentialVersion, boolean enabled, boolean staffAdmin) {
            super(name, password, enabled, true, true, true, staffAdmin
                    ? AuthorityUtils.createAuthorityList("ROLE_" + role, "ROLE_STAFF_ADMIN")
                    : AuthorityUtils.createAuthorityList("ROLE_" + role));
            this.credentialVersion = credentialVersion;
        }
    }
}
