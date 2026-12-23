package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AccountController {
    private final Accounts accounts;

    AccountController(Accounts accounts) {
        this.accounts = accounts;
    }

    record Csrf(String csrfToken) {}
    record Recovery(String recoveryCode) {}
    record Registration(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 72) String password) {}
    record PasswordReset(
            @NotBlank @Size(max = 254) String identifier,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String recoveryCode,
            @NotBlank @Size(min = 12, max = 72) String password) {}
    record AddEmail(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password) {}

    @GetMapping("/csrf")
    Csrf csrf(CsrfToken token) {
        return new Csrf(token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Recovery register(@Valid @RequestBody Registration input) {
        return new Recovery(accounts.register(input.email(), input.password()));
    }

    @PostMapping("/reset-password")
    Recovery reset(@Valid @RequestBody PasswordReset input) {
        return new Recovery(accounts.reset(input.identifier(), input.recoveryCode(), input.password()));
    }

    @PostMapping("/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addEmail(@Valid @RequestBody AddEmail input, Authentication user) {
        accounts.addEmail(user.getName(), input.email(), input.password());
    }
}
