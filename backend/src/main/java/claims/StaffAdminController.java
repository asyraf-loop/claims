package claims;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
class StaffAdminController {
    record Invite(@NotBlank @Email @Size(max = 254) String email, @Size(max = 64) String team) {}
    record Activation(String email, String code) {}
    record Team(@NotNull @Size(max = 64) String team) {}
    record Reassignment(@NotBlank @Size(max = 64) String officerId) {}

    private final Accounts accounts;
    private final ClaimsService claims;

    StaffAdminController(Accounts accounts, ClaimsService claims) {
        this.accounts = accounts;
        this.claims = claims;
    }

    @GetMapping("/officers")
    List<Accounts.Officer> officers() {
        return accounts.roster();
    }

    @PostMapping("/officers")
    @ResponseStatus(HttpStatus.CREATED)
    Activation invite(@Valid @RequestBody Invite invite) {
        return new Activation(invite.email(), accounts.provisionOfficer(invite.email(), invite.team()));
    }

    @PostMapping("/officers/{id}/team")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setTeam(@PathVariable String id, @Valid @RequestBody Team request) {
        accounts.setTeam(id, request.team());
    }

    @PostMapping("/officers/{id}/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disable(@PathVariable String id) {
        accounts.disableOfficer(id);
    }

    @PostMapping("/claims/{id}/assign")
    ClaimViews.Detail assign(@PathVariable UUID id, @Valid @RequestBody Reassignment request, Authentication admin) {
        return claims.reassign(id, admin.getName(), request.officerId());
    }
}
