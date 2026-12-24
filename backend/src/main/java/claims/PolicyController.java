package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
class PolicyController {
    record NewPolicy(@NotBlank @Pattern(regexp = "[A-Za-z0-9-]{3,32}") String number,
                     @NotBlank @Email @Size(max = 254) String claimantEmail, @NotNull Claim.Type type,
                     @NotNull LocalDate startsOn, @NotNull LocalDate endsOn,
                     @NotBlank @Pattern(regexp = "MYR|SGD|HKD|AUD|THB|IDR") String currency,
                     @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal limit,
                     @NotNull @PositiveOrZero @Digits(integer = 12, fraction = 2) BigDecimal deductible) {}

    private final PolicyBook policies;

    PolicyController(PolicyBook policies) {
        this.policies = policies;
    }

    @GetMapping("/api/policies")
    List<PolicyBook.Policy> owned(Authentication claimant) {
        return policies.list(claimant.getName());
    }

    @PostMapping("/api/admin/policies")
    @ResponseStatus(HttpStatus.CREATED)
    PolicyBook.Policy create(@Valid @RequestBody NewPolicy input) {
        return policies.create(input.number(), input.claimantEmail(), input.type(), input.startsOn(), input.endsOn(),
                input.currency(), input.limit(), input.deductible());
    }
}
