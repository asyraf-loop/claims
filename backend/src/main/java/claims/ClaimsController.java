package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class ClaimsController {
    private static final String SUPPORTED_CURRENCIES = "MYR|SGD|HKD|AUD|THB|IDR";
    private final ClaimsService claims;
    private final Accounts accounts;
    private final TeamReporting reporting;

    ClaimsController(ClaimsService claims, Accounts accounts, TeamReporting reporting) {
        this.claims = claims;
        this.accounts = accounts;
        this.reporting = reporting;
    }

    record CurrentUser(String accountId, String email, String role, boolean staffAdmin, String csrfToken) {}
    record NewClaim(
            @NotNull Claim.Type type,
            @NotNull @PastOrPresent LocalDate incidentDate,
            @NotBlank @Size(max = 2000) String description,
            @NotBlank @Pattern(regexp = SUPPORTED_CURRENCIES) String currency,
            @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal estimatedLoss, @Size(max = 32) String policyNumber) {}
    record Note(@NotBlank @Size(max = 2000) String note) {}
    record EvidenceResponse(@NotBlank @Size(max = 2000) String note, @NotNull MultipartFile evidence) {}
    enum Outcome { SETTLE, REJECT }
    record Decision(
            @NotNull Outcome outcome,
            @Positive @Digits(integer = 12, fraction = 2) BigDecimal approvedAmount,
            @NotBlank @Size(max = 2000) String note) {}

    @GetMapping("/me")
    CurrentUser currentUser(Authentication user, CsrfToken csrf) {
        return new CurrentUser(user.getName(), accounts.emailFor(user.getName()),
                ClaimsService.isOfficer(user) ? "OFFICER" : "CLAIMANT",
                user.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_STAFF_ADMIN")), csrf.getToken());
    }

    @GetMapping("/claims")
    List<ClaimViews.Item> list(Authentication user) {
        return claims.list(user);
    }

    @GetMapping("/claims/{id}")
    ClaimViews.Detail detail(@PathVariable UUID id, Authentication user) {
        return claims.detail(id, user);
    }

    @PostMapping(path = "/claims", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ClaimViews.Detail> file(@Valid @RequestBody NewClaim request, Authentication user) {
        return fileClaim(request, null, user);
    }

    @PostMapping(path = "/claims", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<ClaimViews.Detail> fileWithEvidence(@Valid @RequestPart("claim") NewClaim request,
                                                        @RequestPart("evidence") MultipartFile evidence, Authentication user) {
        return fileClaim(request, evidence, user);
    }

    private ResponseEntity<ClaimViews.Detail> fileClaim(NewClaim request, MultipartFile evidence, Authentication user) {
        var claim = claims.file(user.getName(), request.type(), request.incidentDate(),
                request.description(), request.currency(), request.estimatedLoss(), request.policyNumber(), evidence);
        return ResponseEntity.created(URI.create("/api/claims/" + claim.id())).body(claim);
    }

    @PostMapping(path = "/claims/{id}/respond", consumes = MediaType.APPLICATION_JSON_VALUE)
    ClaimViews.Detail respond(@PathVariable UUID id, @Valid @RequestBody Note request, Authentication user) {
        return claims.respond(id, user.getName(), request.note(), null);
    }

    @PostMapping(path = "/claims/{id}/respond", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ClaimViews.Detail respondWithEvidence(@PathVariable UUID id, @Valid @ModelAttribute EvidenceResponse request,
                                          Authentication user) {
        return claims.respond(id, user.getName(), request.note(), request.evidence());
    }

    @GetMapping("/claims/{id}/evidence/{evidenceId}")
    ResponseEntity<byte[]> downloadEvidence(@PathVariable UUID id, @PathVariable UUID evidenceId, Authentication user) {
        var file = claims.downloadEvidence(id, evidenceId, user);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.bytes().length)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.bytes());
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

    @GetMapping("/staff/performance")
    TeamReporting.Report performance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate through) {
        return reporting.report(from, through);
    }

    @GetMapping("/staff/needs-action")
    ClaimViews.ActionQueue needsAction(Authentication user) {
        return claims.needsAction(user.getName());
    }

    @GetMapping("/staff/claim-amounts")
    ClaimViews.EstimateChart estimates(
            @RequestParam(defaultValue = "MYR") @Pattern(regexp = SUPPORTED_CURRENCIES) String currency,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate through,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000000) int page) {
        LocalDate first = from == null ? LocalDate.of(1, 1, 1) : from;
        LocalDate last = through == null ? LocalDate.of(9999, 12, 31) : through;
        if (last.isBefore(first)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date must be on or after the start date.");
        }
        return claims.estimates(currency, first, last, page);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentChange() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Another user updated this claim. Refresh and try again.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail oversizedEvidence() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "Evidence must be 5 MB or smaller.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException failure) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Check the highlighted request fields.");
        problem.setProperty("errors", failure.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage()).toList());
        return problem;
    }
}
