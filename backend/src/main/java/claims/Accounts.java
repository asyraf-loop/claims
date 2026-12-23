package claims;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
class Accounts implements UserDetailsService {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final SecureRandom randomness = new SecureRandom();

    Accounts(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    @Override
    public AccountUser loadUserByUsername(String name) {
        return jdbc.sql("""
                select username, password_hash, role, credential_version from claim_accounts
                where email = :login or (email is null and username = :login)
                """).param("login", normalize(name))
                .query((row, index) -> new AccountUser(row.getString("username"), row.getString("password_hash"),
                        row.getString("role"), row.getLong("credential_version")))
                .optional().orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }

    boolean isCurrent(AccountUser principal) {
        return jdbc.sql("select credential_version from claim_accounts where username = :name")
                .param("name", principal.getUsername()).query(Long.class).optional()
                .filter(version -> version == principal.credentialVersion).isPresent();
    }

    String register(String email, String password) {
        String code = recoveryCode();
        try {
            insert(UUID.randomUUID().toString(), normalize(email), passwords.encode(checkPassword(password)),
                    "CLAIMANT", digest(code));
        } catch (DuplicateKeyException duplicate) {
            throw emailInUse();
        }
        return code;
    }

    String emailFor(String accountId) {
        return jdbc.sql("select email from claim_accounts where username = :accountId")
                .param("accountId", accountId).query(String.class).optional().orElse(null);
    }

    void addEmail(String accountId, String email, String password) {
        String storedPassword = jdbc.sql("select password_hash from claim_accounts where username = :accountId")
                .param("accountId", accountId).query(String.class).single();
        if (!passwords.matches(checkPassword(password), storedPassword)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The current password is incorrect.");
        }
        try {
            int changed = jdbc.sql("""
                    update claim_accounts set email = :email
                    where username = :accountId and email is null and password_hash = :password
                    """).param("email", normalize(email)).param("accountId", accountId)
                    .param("password", storedPassword).update();
            if (changed != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The account changed. Refresh and try again.");
            }
        } catch (DuplicateKeyException duplicate) {
            throw emailInUse();
        }
    }

    String reset(String identifier, String oldCode, String newPassword) {
        String replacement = recoveryCode();
        int changed = jdbc.sql("""
                update claim_accounts
                set password_hash = :password, recovery_hash = :replacement, credential_version = credential_version + 1
                where (email = :login or (email is null and username = :login)) and recovery_hash = :previous
                """)
                .param("password", passwords.encode(checkPassword(newPassword)))
                .param("replacement", digest(replacement))
                .param("login", normalize(identifier))
                .param("previous", digest(oldCode))
                .update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The sign-in address or recovery code is invalid.");
        }
        return replacement;
    }

    @Bean
    ApplicationRunner seedDemoAccounts() {
        return args -> {
            for (String name : new String[]{"claimant", "claimant2", "officer", "officer2"}) {
                if (jdbc.sql("select count(*) from claim_accounts where username = :name").param("name", name)
                        .query(Integer.class).single() == 0) {
                    insert(name, name + "@example.test", passwords.encode("claims-demo"),
                            name.startsWith("officer") ? "OFFICER" : "CLAIMANT", null);
                }
            }
        };
    }

    private void insert(String name, String email, String hash, String role, String recoveryHash) {
        jdbc.sql("""
                insert into claim_accounts (username, email, password_hash, role, recovery_hash)
                values (:name, :email, :hash, :role, :recovery)
                """).param("name", name).param("email", email).param("hash", hash)
                .param("role", role).param("recovery", recoveryHash).update();
    }

    private static ResponseStatusException emailInUse() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "That email address is already in use.");
    }

    private static String normalize(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    private static String checkPassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password of at most 72 UTF-8 bytes.");
        }
        return password;
    }

    private String recoveryCode() {
        byte[] bytes = new byte[32];
        randomness.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String digest(String code) {
        try {
            byte[] hashed = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    static final class AccountUser extends User {
        private final long credentialVersion;

        AccountUser(String name, String password, String role, long credentialVersion) {
            super(name, password, User.withUsername(name).password(password).roles(role).build().getAuthorities());
            this.credentialVersion = credentialVersion;
        }
    }
}
