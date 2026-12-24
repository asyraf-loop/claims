package claims;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.apache.commons.codec.binary.Base32;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.OptionalLong;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;

@Service
class OfficerMfa {
    private static final String SETUP = "claims.otp.setup";
    private static final String VERIFIED = "claims.otp.verified";

    record Enrollment(String secret) {}
    private record Setup(String account, byte[] secret, Instant expires) {}

    private final JdbcClient jdbc;
    private final Accounts accounts;
    private final boolean required;
    private final SecretKey encryptionKey;
    private final SecureRandom random = new SecureRandom();
    private final Base32 base32 = new Base32();
    private final TimeBasedOneTimePasswordGenerator totp = new TimeBasedOneTimePasswordGenerator();

    OfficerMfa(JdbcClient jdbc, Accounts accounts,
               @Value("${claims.mfa.key:}") String key,
               @Value("${claims.mfa.key-file:./data/mfa.key}") String keyFile,
               @Value("${claims.mfa.required:false}") boolean required) throws IOException {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.required = required;
        Path file = Path.of(keyFile);
        String configured = key.isBlank() && Files.isRegularFile(file) ? Files.readString(file).strip() : key.strip();
        if (configured.isBlank()) {
            if (required) throw new IllegalArgumentException("Required officer MFA needs a stable encryption key.");
            encryptionKey = null;
        } else {
            byte[] decoded = Base64.getDecoder().decode(configured);
            if (decoded.length != 32) throw new IllegalArgumentException("The MFA encryption key must contain 32 bytes.");
            encryptionKey = new SecretKeySpec(decoded, "AES");
        }
    }

    boolean required() { return required; }
    boolean available() { return encryptionKey != null; }

    boolean enabled(String account) {
        return jdbc.sql("select mfa_secret is not null from claim_accounts where account_id = :id")
                .param("id", account).query(Boolean.class).optional().orElse(false);
    }

    boolean sessionVerified(String account, HttpSession session) {
        return session != null && account.equals(session.getAttribute(VERIFIED));
    }

    void clearSession(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SETUP);
            session.removeAttribute(VERIFIED);
        }
    }

    Enrollment start(String account, String password, HttpSession session) {
        requireKey();
        if (enabled(account)) throw new ResponseStatusException(HttpStatus.CONFLICT, "An authenticator is already enrolled.");
        if (!accounts.matchesPassword(account, password)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect.");
        }
        byte[] secret = new byte[20];
        random.nextBytes(secret);
        session.setAttribute(SETUP, new Setup(account, secret, Instant.now().plusSeconds(600)));
        return new Enrollment(base32.encodeToString(secret).replace("=", ""));
    }

    void enroll(String account, String code, HttpServletRequest request) {
        requireKey();
        var session = request.getSession();
        if (!(session.getAttribute(SETUP) instanceof Setup setup) || !account.equals(setup.account)
                || !setup.expires.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start a new authenticator setup.");
        }
        long step = checkedStep(setup.secret, code);
        int changed = jdbc.sql("""
                update claim_accounts set mfa_secret = :secret, mfa_last_step = :step
                where account_id = :id and role = 'OFFICER' and enabled = true and mfa_secret is null
                """).param("secret", encrypt(account, setup.secret)).param("step", step).param("id", account).update();
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "An authenticator is already enrolled.");
        verifySession(account, request);
    }

    void challenge(String account, String code, HttpServletRequest request) {
        requireKey();
        String secret = jdbc.sql("""
                select mfa_secret from claim_accounts where account_id = :id and role = 'OFFICER' and enabled = true
                and mfa_secret is not null
                """).param("id", account).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enroll an authenticator first."));
        long step = checkedStep(decrypt(account, secret), code);
        int used = jdbc.sql("""
                update claim_accounts set mfa_last_step = :step
                where account_id = :id and enabled = true and mfa_secret = :secret
                  and (mfa_last_step is null or mfa_last_step < :step)
                """).param("id", account).param("step", step).param("secret", secret).update();
        if (used != 1) throw badCode();
        verifySession(account, request);
    }

    void reset(String email) {
        int count = jdbc.sql("""
                update claim_accounts set mfa_secret = null, mfa_last_step = null, credential_version = credential_version + 1
                where email = :email and role = 'OFFICER' and enabled = true
                """).param("email", email.strip().toLowerCase(java.util.Locale.ROOT)).update();
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active officer account not found.");
    }

    private void verifySession(String account, HttpServletRequest request) {
        var session = request.getSession();
        session.removeAttribute(SETUP);
        request.changeSessionId();
        session.setAttribute(VERIFIED, account);
    }

    private long checkedStep(byte[] secret, String code) {
        var key = new SecretKeySpec(secret, totp.getAlgorithm());
        long current = Instant.now().getEpochSecond() / 30;
        OptionalLong step = java.util.stream.LongStream.of(current, current - 1, current + 1)
                .filter(candidate -> matches(key, candidate, code)).findFirst();
        return step.orElseThrow(OfficerMfa::badCode);
    }

    private boolean matches(SecretKey key, long step, String code) {
        try {
            return MessageDigest.isEqual(code.getBytes(US_ASCII),
                    totp.generateOneTimePasswordString(key, Instant.ofEpochSecond(30 * step)).getBytes(US_ASCII));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Could not verify the authenticator.", failure);
        }
    }

    private String encrypt(String account, byte[] secret) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        var encrypted = crypt(Cipher.ENCRYPT_MODE, account, nonce, secret);
        var result = java.nio.ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted);
        return Base64.getEncoder().encodeToString(result.array());
    }

    private byte[] decrypt(String account, String secret) {
        var data = java.nio.ByteBuffer.wrap(Base64.getDecoder().decode(secret));
        byte[] nonce = new byte[12];
        data.get(nonce);
        byte[] encrypted = new byte[data.remaining()];
        data.get(encrypted);
        return crypt(Cipher.DECRYPT_MODE, account, nonce, encrypted);
    }

    private byte[] crypt(int mode, String account, byte[] nonce, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, encryptionKey, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(account.getBytes(UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Could not access the authenticator key.", failure);
        }
    }

    private void requireKey() {
        if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Authenticator setup is not configured.");
    }

    private static ResponseStatusException badCode() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "The authenticator code is invalid, expired, or already used.");
    }
}
