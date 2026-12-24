package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/claims/{id}/payout")
class PayoutController {
    record External(@NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
                    @NotNull @PastOrPresent LocalDate paidOn, @NotBlank @Size(max = 120) String reference) {}
    record Sandbox(@NotBlank @Pattern(regexp = "acct_[A-Za-z0-9]{5,55}") String destination) {}
    private final Payouts payouts;

    PayoutController(Payouts payouts) {
        this.payouts = payouts;
    }

    @PostMapping("/external")
    Payouts.View record(@PathVariable UUID id, @Valid @RequestBody External input, Authentication admin) {
        return payouts.recordExternal(id, admin.getName(), input.amount(), input.paidOn(), input.reference());
    }

    @PostMapping("/sandbox")
    Payouts.View sandbox(@PathVariable UUID id, @Valid @RequestBody Sandbox input, Authentication admin) {
        return payouts.sandbox(id, admin.getName(), input.destination());
    }
}
