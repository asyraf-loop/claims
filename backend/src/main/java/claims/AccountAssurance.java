package claims;

import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
class AccountAssurance {
    record State(boolean emailVerified, boolean emailAvailable, boolean emailRequired, boolean mfaAvailable,
                 boolean mfaEnabled, boolean mfaRequired) {
        boolean accessPending() { return emailRequired || mfaRequired; }
    }

    private final EmailVerification email;
    private final OfficerMfa mfa;

    AccountAssurance(EmailVerification email, OfficerMfa mfa) {
        this.email = email;
        this.mfa = mfa;
    }

    State state(Authentication user, HttpSession session) {
        boolean officer = ClaimsService.isOfficer(user);
        boolean verified = email.verified(user.getName());
        boolean enrolled = officer && mfa.enabled(user.getName());
        return new State(verified, email.available(), email.required() && !verified, officer && mfa.available(),
                enrolled, officer && (enrolled || mfa.required()) && !mfa.sessionVerified(user.getName(), session));
    }
}
