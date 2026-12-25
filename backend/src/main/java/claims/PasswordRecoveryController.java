package claims;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth/password-reset")
class PasswordRecoveryController {
    private static final String PENDING_EMAIL = PasswordRecoveryController.class.getName() + ".email";
    private static final String RESET_GRANT = PasswordRecoveryController.class.getName() + ".grant";

    private final PasswordRecovery recovery;
    private final Accounts accounts;

    PasswordRecoveryController(PasswordRecovery recovery, Accounts accounts) {
        this.recovery = recovery;
        this.accounts = accounts;
    }

    record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {}
    record Pin(@NotBlank @Pattern(regexp = "[0-9]{6}") String pin) {}
    record NewPassword(
            @NotBlank @Size(min = Accounts.MIN_PASSWORD_LENGTH, max = 72) String password,
            @NotBlank @Size(max = 72) String confirmPassword) {}
    private record Grant(String email, String token) {}

    @PostMapping("/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestPin(@Valid @RequestBody EmailRequest input, HttpSession session) {
        if (!recovery.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email password reset is unavailable. You can use a saved recovery code.");
        }
        String email = Accounts.normalize(input.email());
        try {
            recovery.sendPin(email);
        } catch (TaskRejectedException busy) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Please try again in a minute.");
        }
        session.setAttribute(PENDING_EMAIL, email);
        session.removeAttribute(RESET_GRANT);
    }

    @PostMapping("/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verifyPin(@Valid @RequestBody Pin input, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        String email = session == null ? null : (String) session.getAttribute(PENDING_EMAIL);
        String token = email == null ? null : recovery.verifyPin(email, input.pin());
        if (token == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PIN is incorrect or expired. Request a new PIN if needed.");
        }
        request.changeSessionId();
        session.removeAttribute(PENDING_EMAIL);
        session.setAttribute(RESET_GRANT, new Grant(email, token));
    }

    @PostMapping("/complete")
    AccountController.Recovery complete(@Valid @RequestBody NewPassword input, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute(RESET_GRANT) instanceof Grant grant)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verify a PIN before setting a new password.");
        }
        if (!input.password().equals(input.confirmPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The passwords do not match.");
        }
        String replacement = accounts.resetWithGrant(grant.email(), grant.token(), input.password());
        session.removeAttribute(RESET_GRANT);
        return new AccountController.Recovery(replacement);
    }
}
