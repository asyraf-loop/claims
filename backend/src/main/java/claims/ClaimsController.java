package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class ClaimsController {
    private final ClaimsService claims;

    ClaimsController(ClaimsService claims) {
        this.claims = claims;
    }

    record CurrentUser(String username, String role, String csrfToken) {}
    record NewClaim(
            @NotNull Claim.Type type,
            @NotNull @PastOrPresent LocalDate incidentDate,
            @NotBlank @Size(max = 2000) String description,
            @NotBlank @Pattern(regexp = "MYR|SGD|HKD|AUD|THB|IDR") String currency,
            @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal estimatedLoss) {}
    record Note(@NotBlank @Size(max = 2000) String note) {}
    enum Outcome { SETTLE, REJECT }
    record Decision(
            @NotNull Outcome outcome,
            @Positive @Digits(integer = 12, fraction = 2) BigDecimal approvedAmount,
            @NotBlank @Size(max = 2000) String note) {}

    @GetMapping("/me")
    CurrentUser currentUser(Authentication user, CsrfToken csrf) {
        return new CurrentUser(user.getName(), ClaimsService.isOfficer(user) ? "OFFICER" : "CLAIMANT", csrf.getToken());
    }

    @GetMapping("/claims")
    List<ClaimViews.Item> list(Authentication user) {
        return claims.list(user);
    }

    @GetMapping("/claims/{id}")
    ClaimViews.Detail detail(@PathVariable UUID id, Authentication user) {
        return claims.detail(id, user);
    }

    @PostMapping("/claims")
    ResponseEntity<ClaimViews.Detail> file(@Valid @RequestBody NewClaim request, Authentication user) {
        var claim = claims.file(user.getName(), request.type(), request.incidentDate(),
                request.description(), request.currency(), request.estimatedLoss());
        return ResponseEntity.created(URI.create("/api/claims/" + claim.id())).body(claim);
    }

    @PostMapping("/claims/{id}/respond")
    ClaimViews.Detail respond(@PathVariable UUID id, @Valid @RequestBody Note request, Authentication user) {
        return claims.respond(id, user.getName(), request.note());
    }

    @PostMapping("/staff/claims/{id}/assign")
    ClaimViews.Detail assign(@PathVariable UUID id, Authentication user) {
        return claims.assign(id, user.getName());
    }

    @PostMapping("/staff/claims/{id}/request-information")
    ClaimViews.Detail requestInformation(@PathVariable UUID id, @Valid @RequestBody Note request, Authentication user) {
        return claims.requestInformation(id, user.getName(), request.note());
    }

    @PostMapping("/staff/claims/{id}/decision")
    ClaimViews.Detail decide(@PathVariable UUID id, @Valid @RequestBody Decision request, Authentication user) {
        return claims.decide(id, user.getName(), request.outcome() == Outcome.SETTLE, request.approvedAmount(), request.note());
    }

    @GetMapping("/staff/summary")
    ClaimViews.Summary summary() {
        return claims.summary();
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentChange() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Another user updated this claim. Refresh and try again.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException failure) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Check the highlighted request fields.");
        problem.setProperty("errors", failure.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage()).toList());
        return problem;
    }
}
