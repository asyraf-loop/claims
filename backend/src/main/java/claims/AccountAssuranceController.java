package claims;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AccountAssuranceController {
    record VerificationCode(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String code) {}
    record Password(@NotBlank @Size(max = 72) String password) {}
    record AuthenticatorCode(@NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}

    private final AccountAssurance assurance;
    private final EmailVerification email;
    private final OfficerMfa mfa;

    AccountAssuranceController(AccountAssurance assurance, EmailVerification email, OfficerMfa mfa) {
        this.assurance = assurance;
        this.email = email;
        this.mfa = mfa;
    }

    @GetMapping("/security")
    AccountAssurance.State status(Authentication user, HttpServletRequest request) {
        return assurance.state(user, request.getSession(false));
    }

    @PostMapping("/email/send")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void send(Authentication user) {
        email.send(user.getName());
    }

    @PostMapping("/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verify(@Valid @RequestBody VerificationCode input, Authentication user) {
        email.verify(user.getName(), input.code());
    }

    @PostMapping("/mfa/setup")
    OfficerMfa.Enrollment setup(@Valid @RequestBody Password input, Authentication user, HttpServletRequest request) {
        return mfa.start(user.getName(), input.password(), request.getSession());
    }

    @PostMapping("/mfa/enroll")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void enroll(@Valid @RequestBody AuthenticatorCode input, Authentication user, HttpServletRequest request) {
        mfa.enroll(user.getName(), input.code(), request);
    }

    @PostMapping("/mfa/challenge")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void challenge(@Valid @RequestBody AuthenticatorCode input, Authentication user, HttpServletRequest request) {
        mfa.challenge(user.getName(), input.code(), request);
    }
}
