package claims;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:claims-test;DB_CLOSE_DELAY=-1",
        "claims.mail.from=claims@fixture.example",
        "claims.mfa.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(ClaimsApiTest.MailCapture.class)
class ClaimsApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired Accounts accounts;
    @Autowired CapturedMail mail;
    private static final String FIXTURE_PASSWORD = "Integration test only 300";
    private static final String FIXTURE_DOMAIN = "@fixture.example";

    @BeforeAll
    void createFixtures() {
        fixture("claimant", "CLAIMANT", true);
        fixture("claimant2", "CLAIMANT", true);
        fixture("officer", "OFFICER", true);
        fixture("officer2", "OFFICER", true);
        fixture("departing", "OFFICER", true);
        fixture("retired", "OFFICER", false);
        fixture("evidence-owner", "CLAIMANT", true);
        fixture("queue-officer", "OFFICER", true);
        fixture("staff-admin-test", "OFFICER", true);
        fixture("mfa-officer", "OFFICER", true);
        fixture("mail-claimant", "CLAIMANT", true);
        fixture("reset-limit", "CLAIMANT", true);
        accounts.grantStaffAdmin("staff-admin-test" + FIXTURE_DOMAIN);
    }

    private void fixture(String name, String role, boolean enabled) {
        jdbc.sql("""
                insert into claim_accounts (account_id, email, password_hash, role, enabled)
                values (:id, :email, :password, :role, :enabled)
                """).param("id", name).param("email", name + FIXTURE_DOMAIN)
                .param("password", passwords.encode(FIXTURE_PASSWORD)).param("role", role)
                .param("enabled", enabled).update();
    }

    @Test
    void anonymousRequestsCannotReadClaims() throws Exception {
        mvc.perform(get("/api/claims")).andExpect(status().isUnauthorized());
    }

    @Test
    void emailVerificationSendsToTheAccountAndConsumesTheCode() throws Exception {
        var owner = login("mail-claimant");
        var unrelated = login("claimant2");
        command(owner, "/api/auth/email/send", "{}").andExpect(status().isNoContent());
        command(owner, "/api/auth/email/send", "{}").andExpect(status().isTooManyRequests());
        org.assertj.core.api.Assertions.assertThat(mail.last.getTo()).containsExactly("mail-claimant" + FIXTURE_DOMAIN);
        String code = mail.last.getText().lines().filter(line -> line.matches("[A-Za-z0-9_-]{43}")).findFirst().orElseThrow();
        String request = json.writeValueAsString(java.util.Map.of("code", code));
        command(unrelated, "/api/auth/email/verify", request).andExpect(status().isBadRequest());
        command(owner, "/api/auth/email/verify", request).andExpect(status().isNoContent());
        command(owner, "/api/auth/email/verify", request).andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/security").session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true));
    }

    @Test
    void officerEnrollmentProtectsNewSessionsAndRejectsAuthenticatorReplay() throws Exception {
        var officer = login("mfa-officer");
        var setup = command(officer, "/api/auth/mfa/setup", json.writeValueAsString(java.util.Map.of("password", FIXTURE_PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        String secret = json.readTree(setup.getResponse().getContentAsString()).get("secret").asText();
        var generator = new com.eatthepath.otp.TimeBasedOneTimePasswordGenerator();
        var key = new javax.crypto.spec.SecretKeySpec(
                new org.apache.commons.codec.binary.Base32().decode(secret), generator.getAlgorithm());
        String firstCode = generator.generateOneTimePasswordString(key, java.time.Instant.now());
        String enrollment = json.writeValueAsString(java.util.Map.of("code", firstCode));
        command(officer, "/api/auth/mfa/enroll", enrollment).andExpect(status().isNoContent());
        mvc.perform(get("/api/staff/summary").session(officer.session())).andExpect(status().isOk());

        var newSession = login("mfa-officer");
        mvc.perform(get("/api/staff/summary").session(newSession.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/security").session(newSession.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaRequired").value(true));
        command(newSession, "/api/auth/mfa/challenge", enrollment).andExpect(status().isBadRequest());
        String nextCode = generator.generateOneTimePasswordString(key, java.time.Instant.now().plusSeconds(30));
        command(newSession, "/api/auth/mfa/challenge", json.writeValueAsString(java.util.Map.of("code", nextCode)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/staff/summary").session(newSession.session())).andExpect(status().isOk());
    }

    static class CapturedMail implements MailSender {
        volatile SimpleMailMessage last;

        @Override
        public void send(SimpleMailMessage message) { last = new SimpleMailMessage(message); }

        String awaitPin(String email) throws InterruptedException {
            for (int attempt = 0; attempt < 100; attempt++) {
                var message = last;
                if (message != null && java.util.Arrays.asList(message.getTo()).contains(email)
                        && "Your Claims Desk password reset PIN".equals(message.getSubject())) {
                    return message.getText().lines().filter(line -> line.matches("[0-9]{6}"))
                            .findFirst().orElseThrow();
                }
                Thread.sleep(30);
            }
            throw new AssertionError("Password reset email did not arrive");
        }

        @Override
        public void send(SimpleMailMessage... messages) {
            for (SimpleMailMessage message : messages) send(message);
        }
    }

    @TestConfiguration
    static class MailCapture {
        @Bean
        CapturedMail capturedMail() { return new CapturedMail(); }
    }

    @Test
    void payoutRecordingRequiresAnAdminExactAmountAndSettledClaim() throws Exception {
        var admin = login("staff-admin-test");
        var owner = login("evidence-owner");
        var officer = login("queue-officer");
        String id = fileClaim(owner, "MYR", "300");
        String route = "/api/admin/claims/" + id + "/payout/external";
        String external = "{\"amount\":250,\"paidOn\":\"2025-01-02\",\"reference\":\"finance-123\"}";
        command(admin, route, external).andExpect(status().isConflict());
        command(officer, "/api/staff/claims/" + id + "/assign", "{}").andExpect(status().isOk());
        command(officer, "/api/staff/claims/" + id + "/decision",
                "{\"outcome\":\"SETTLE\",\"approvedAmount\":250,\"note\":\"Reviewed.\"}").andExpect(status().isOk());
        command(officer, route, external).andExpect(status().isForbidden());
        command(admin, route, external.replace("250", "275")).andExpect(status().isBadRequest());
        command(admin, route, external).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalReference").value("finance-123"));
        command(admin, route, external).andExpect(status().isOk());
        command(admin, route, external.replace("finance-123", "finance-456")).andExpect(status().isConflict());
        command(admin, "/api/admin/claims/" + id + "/payout/sandbox", "{\"destination\":\"acct_1234567\"}")
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/claims/" + id).session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.payout.paidOn").value("2025-01-02"))
                .andExpect(jsonPath("$.payout.externalReference").isEmpty());
    }

    @Test
    void linkedPolicyAppliesDatesOwnershipLimitAndDeductible() throws Exception {
        var admin = login("staff-admin-test");
        var officer = login("queue-officer");
        var owner = login("evidence-owner");
        var other = login("claimant2");
        String policy = """
                {"number":"MOTOR-123","claimantEmail":"evidence-owner@fixture.example","type":"MOTOR",
                 "startsOn":"2025-01-01","endsOn":"2025-12-31","currency":"MYR","limit":600,"deductible":100}
                """;
        command(officer, "/api/admin/policies", policy).andExpect(status().isForbidden());
        command(admin, "/api/admin/policies", policy).andExpect(status().isCreated());
        String payload = """
                {"type":"MOTOR","incidentDate":"%s","description":"Linked policy claim",
                 "currency":"MYR","estimatedLoss":800,"policyNumber":"MOTOR-123"}
                """;
        command(other, "/api/claims", payload.formatted("2025-01-01")).andExpect(status().isNotFound());
        command(owner, "/api/claims", payload.formatted("2024-12-31")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.coverage.maximumPayable").value(0));
        var result = command(owner, "/api/claims", payload.formatted("2025-01-01")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.coverage.maximumPayable").value(600)).andReturn();
        String id = json.readTree(result.getResponse().getContentAsString()).get("id").asText();
        command(officer, "/api/staff/claims/" + id + "/assign", "{}").andExpect(status().isOk());
        command(officer, "/api/staff/claims/" + id + "/decision",
                "{\"outcome\":\"SETTLE\",\"approvedAmount\":650,\"note\":\"Reviewed.\"}").andExpect(status().isBadRequest());
        command(officer, "/api/staff/claims/" + id + "/decision",
                "{\"outcome\":\"SETTLE\",\"approvedAmount\":600,\"note\":\"Reviewed.\"}").andExpect(status().isOk());
    }

    @Test
    void staffAdminCanInviteOrganizeAndDeactivateOfficersAndReassignOpenClaims() throws Exception {
        var admin = login("staff-admin-test");
        var ordinaryOfficer = login("officer2");
        var claimant = login("evidence-owner");
        mvc.perform(get("/api/admin/officers").session(ordinaryOfficer.session())).andExpect(status().isForbidden());
        String email = "invitee@fixture.example";
        var invited = command(admin, "/api/admin/officers", "{\"email\":\"" + email + "\",\"team\":\"Motor\"}")
                .andExpect(status().isCreated()).andReturn();
        String code = json.readTree(invited.getResponse().getContentAsString()).get("code").asText();
        command(anonymousSession(), "/api/auth/reset-password", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", FIXTURE_PASSWORD, "recoveryCode", code))).andExpect(status().isOk());
        var loggedIn = passwordLogin(anonymousSession(), email, FIXTURE_PASSWORD)
                .andExpect(status().isNoContent()).andReturn();
        var officerSession = (MockHttpSession) loggedIn.getRequest().getSession(false);
        var profile = mvc.perform(get("/api/me").session(officerSession)).andExpect(status().isOk()).andReturn();
        String officerId = json.readTree(profile.getResponse().getContentAsString()).get("accountId").asText();
        command(admin, "/api/admin/officers/" + officerId + "/team", "{\"team\":\"Property\"}")
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/officers").session(admin.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + officerId + "')].team").value(org.hamcrest.Matchers.contains("Property")));
        String id = waitingForInformation(claimant, ordinaryOfficer);
        command(admin, "/api/admin/claims/" + id + "/assign", "{\"officerId\":\"" + officerId + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.officer").value(officerId))
                .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"));
        command(admin, "/api/admin/officers/" + officerId + "/disable", "{}").andExpect(status().isNoContent());
        mvc.perform(get("/api/me").session(officerSession)).andExpect(status().isUnauthorized());
    }

    @Test
    void claimantCanAttachEvidenceAtFilingAndAnInvalidFileRollsBackCreation() throws Exception {
        var owner = login("evidence-owner");
        byte[] payload = """
                {"type":"MOTOR","incidentDate":"2025-01-02","description":"Evidence at filing",
                 "currency":"MYR","estimatedLoss":250}
                """.getBytes(US_ASCII);
        var claim = new MockMultipartFile("claim", "", "application/json", payload);
        var before = mvc.perform(get("/api/claims").session(owner.session())).andReturn();
        int count = json.readTree(before.getResponse().getContentAsString()).size();
        var bad = new MockMultipartFile("evidence", "notes.pdf", "application/pdf", "plain notes".getBytes(US_ASCII));
        mvc.perform(multipart("/api/claims").file(claim).file(bad).session(owner.session())
                        .header("X-CSRF-TOKEN", owner.csrf()))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(get("/api/claims").session(owner.session())).andExpect(jsonPath("$.length()").value(count));

        byte[] pdf = "%PDF-1.7\n%%EOF\n".getBytes(US_ASCII);
        var file = new MockMultipartFile("evidence", "photos.pdf", "application/pdf", pdf);
        var saved = mvc.perform(multipart("/api/claims").file(claim).file(file).session(owner.session())
                        .header("X-CSRF-TOKEN", owner.csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.history[0].evidence.fileName").value("photos.pdf"))
                .andReturn();
        var body = json.readTree(saved.getResponse().getContentAsString());
        mvc.perform(get("/api/claims/" + body.get("id").asText() + "/evidence/"
                        + body.at("/history/0/evidence/id").asText()).session(owner.session()))
                .andExpect(status().isOk()).andExpect(content().bytes(pdf));
    }

    @Test
    void teamPerformanceReportsMilestonesAndCurrentAgeForTheFilingCohort() throws Exception {
        var claimant = login("evidence-owner");
        var staff = login("queue-officer");
        String closed = waitingForInformation(claimant, staff);
        command(claimant, "/api/claims/" + closed + "/respond", "{\"note\":\"Details.\"}").andExpect(status().isOk());
        command(staff, "/api/staff/claims/" + closed + "/decision",
                "{\"outcome\":\"REJECT\",\"note\":\"Outside coverage.\"}").andExpect(status().isOk());
        String open = fileClaim(claimant, "MYR", "400");
        var filed = java.time.OffsetDateTime.parse("2024-10-15T00:00:00Z");
        for (String id : java.util.List.of(open, closed)) {
            jdbc.sql("update claim_history set occurred_at = :filed where claim_id = :id and entry_index = 0")
                    .param("filed", filed).param("id", java.util.UUID.fromString(id)).update();
        }
        jdbc.sql("""
                update claim_history set occurred_at = case when event_type = 'ASSIGNED' then :assignment else :decision end
                where claim_id = :claim and event_type in ('ASSIGNED', 'REJECTED')
                """).param("assignment", filed.plusHours(2)).param("decision", filed.plusHours(25))
                .param("claim", java.util.UUID.fromString(closed)).update();
        String route = "/api/staff/performance?from=2024-10-15&through=2024-10-15";
        mvc.perform(get(route).session(claimant.session())).andExpect(status().isForbidden());
        mvc.perform(get(route).session(staff.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.filed").value(2))
                .andExpect(jsonPath("$.averageAssignmentHours").value(2))
                .andExpect(jsonPath("$.averageDecisionHours").value(25))
                .andExpect(jsonPath("$.sevenDaysOrMore").value(1));
    }

    @Test
    void notificationBelongsToTheClaimantAndReadIsIdempotent() throws Exception {
        var owner = login("evidence-owner");
        var staff = login("queue-officer");
        var other = login("claimant2");
        String claim = waitingForInformation(owner, staff);
        var response = mvc.perform(get("/api/notifications").session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].claimId").value(claim))
                .andExpect(jsonPath("$[0].eventType").value("INFORMATION_REQUESTED"))
                .andExpect(jsonPath("$[0].read").value(false)).andReturn();
        String id = json.readTree(response.getResponse().getContentAsString()).at("/0/id").asText();
        command(other, "/api/notifications/" + id + "/read", "{}").andExpect(status().isNotFound());
        command(owner, "/api/notifications/" + id + "/read", "{}").andExpect(status().isNoContent());
        command(owner, "/api/notifications/" + id + "/read", "{}").andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").session(staff.session())).andExpect(status().isForbidden());
        command(owner, "/api/claims/" + claim + "/respond", "{\"note\":\"Details sent.\"}").andExpect(status().isOk());
        command(staff, "/api/staff/claims/" + claim + "/decision",
                "{\"outcome\":\"REJECT\",\"note\":\"Outside coverage.\"}").andExpect(status().isOk());
        mvc.perform(get("/api/notifications").session(owner.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("REJECTED"))
                .andExpect(jsonPath("$[0].read").value(false));
    }

    @Test
    void officerActionQueueOrdersWorkAndRemovesItemsWhenTheyProgress() throws Exception {
        String queue = "/api/staff/needs-action";
        var owner = login("evidence-owner");
        var officer = login("queue-officer");
        var otherOfficer = login("officer2");
        mvc.perform(get(queue)).andExpect(status().isUnauthorized());
        mvc.perform(get(queue).session(owner.session())).andExpect(status().isForbidden());

        String olderSubmission = fileClaim(owner, "MYR", "700");
        String newerSubmission = fileClaim(owner, "MYR", "850");
        String laterReply = waitingForInformation(owner, officer);
        String earlierReply = waitingForInformation(owner, officer);
        String stillWaiting = waitingForInformation(owner, officer);
        String anotherOfficersClaim = waitingForInformation(owner, otherOfficer);
        for (String claim : java.util.List.of(earlierReply, laterReply, anotherOfficersClaim)) {
            command(owner, "/api/claims/" + claim + "/respond", "{\"note\":\"Here is the estimate.\"}")
                    .andExpect(status().isOk());
        }

        mvc.perform(get(queue).session(officer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.replies[*].id")
                        .value(org.hamcrest.Matchers.contains(earlierReply, laterReply)))
                .andExpect(jsonPath("$.replies[0].waitingSince").isNotEmpty())
                .andExpect(jsonPath("$.unassigned[*].id")
                        .value(org.hamcrest.Matchers.containsInRelativeOrder(olderSubmission, newerSubmission)))
                .andExpect(jsonPath("$.unassigned[*].id").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem(stillWaiting))));
        mvc.perform(get(queue).session(otherOfficer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.replies[*].id").value(org.hamcrest.Matchers.hasItem(anotherOfficersClaim)))
                .andExpect(jsonPath("$.replies[*].id")
                        .value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(earlierReply))));

        command(officer, "/api/staff/claims/" + olderSubmission + "/assign", "{}")
                .andExpect(status().isOk());
        command(officer, "/api/staff/claims/" + earlierReply + "/request-information",
                "{\"note\":\"Please provide the itemized estimate.\"}").andExpect(status().isOk());
        mvc.perform(get(queue).session(officer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.replies[*].id").value(org.hamcrest.Matchers.contains(laterReply)));
        command(owner, "/api/claims/" + earlierReply + "/respond", "{\"note\":\"Here is the itemized estimate.\"}")
                .andExpect(status().isOk());
        mvc.perform(get(queue).session(officer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.replies[*].id")
                        .value(org.hamcrest.Matchers.contains(laterReply, earlierReply)));
        command(officer, "/api/staff/claims/" + laterReply + "/decision",
                "{\"outcome\":\"REJECT\",\"note\":\"Outside coverage.\"}").andExpect(status().isOk());
        command(officer, "/api/staff/claims/" + earlierReply + "/request-information",
                "{\"note\":\"Please confirm the date.\"}").andExpect(status().isOk());
        mvc.perform(get(queue).session(officer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.replies").isEmpty())
                .andExpect(jsonPath("$.unassigned[*].id").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem(olderSubmission))))
                .andExpect(jsonPath("$.unassigned[*].id").value(org.hamcrest.Matchers.hasItem(newerSubmission)));
    }

    @Test
    void evidenceStaysWithTheResponseAndOnlyAuthorizedUsersCanDownloadIt() throws Exception {
        var owner = login("evidence-owner");
        var otherClaimant = login("claimant2");
        var officer = login("officer");
        String claim = waitingForInformation(owner, officer);
        String responseRoute = "/api/claims/" + claim + "/respond";
        byte[] pdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n".getBytes(US_ASCII);
        var attachment = new MockMultipartFile("evidence", "Repair estimate.pdf", "application/pdf", pdf);
        mvc.perform(multipart(responseRoute).file(attachment).param("note", "The estimate is attached.")
                        .session(owner.session()))
                .andExpect(status().isForbidden());
        respondWithEvidence(otherClaimant, responseRoute, attachment).andExpect(status().isNotFound());
        respondWithEvidence(officer, responseRoute, attachment).andExpect(status().isForbidden());
        var response = respondWithEvidence(owner, responseRoute, attachment)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW"))
                .andExpect(jsonPath("$.history[3].eventType").value("INFORMATION_RECEIVED"))
                .andExpect(jsonPath("$.history[3].evidence.fileName").value("Repair estimate.pdf"))
                .andReturn();
        String evidenceId = json.readTree(response.getResponse().getContentAsString())
                .at("/history/3/evidence/id").asText();
        String download = "/api/claims/" + claim + "/evidence/" + evidenceId;
        mvc.perform(get(download)).andExpect(status().isUnauthorized());
        mvc.perform(get(download).session(otherClaimant.session())).andExpect(status().isNotFound());
        mvc.perform(get(download).session(officer.session()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/octet-stream"))
                .andExpect(content().bytes(pdf))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Repair estimate.pdf\""))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get(download).session(owner.session())).andExpect(status().isOk());
        String unrelatedClaim = fileClaim(owner, "MYR", "100");
        mvc.perform(get("/api/claims/" + unrelatedClaim + "/evidence/" + evidenceId).session(officer.session()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/claims/" + claim).session(officer.session()))
                .andExpect(jsonPath("$.history[3].evidence.id").value(evidenceId));
        respondWithEvidence(owner, responseRoute, attachment).andExpect(status().isConflict());
    }

    @Test
    void rejectedEvidenceDoesNotAdvanceTheClaimOrAddAHistoryEntry() throws Exception {
        var owner = login("evidence-owner");
        var officer = login("officer");
        String claim = waitingForInformation(owner, officer);
        String route = "/api/claims/" + claim + "/respond";
        var invalidPdf = new MockMultipartFile("evidence", "estimate.pdf", "application/pdf",
                "ordinary text".getBytes(US_ASCII));
        respondWithEvidence(owner, route, invalidPdf).andExpect(status().isUnsupportedMediaType());
        var largeFile = new MockMultipartFile("evidence", "estimate.pdf", "application/pdf",
                new byte[5 * 1024 * 1024 + 1]);
        respondWithEvidence(owner, route, largeFile).andExpect(status().isContentTooLarge());
        mvc.perform(get("/api/claims/" + claim).session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"))
                .andExpect(jsonPath("$.history.length()").value(3));
        command(owner, route, "{\"note\":\"A text-only response is still accepted.\"}").andExpect(status().isOk());
    }

    private String waitingForInformation(Login owner, Login officer) throws Exception {
        String claim = fileClaim(owner, "MYR", "1250");
        String staffClaim = "/api/staff/claims/" + claim;
        command(officer, staffClaim + "/assign", "{}").andExpect(status().isOk());
        command(officer, staffClaim + "/request-information", "{\"note\":\"Please attach a repair estimate.\"}")
                .andExpect(status().isOk());
        return claim;
    }

    private ResultActions respondWithEvidence(Login actor, String route, MockMultipartFile attachment) throws Exception {
        return mvc.perform(multipart(route).file(attachment).param("note", "The estimate is attached.")
                .session(actor.session()).header("X-CSRF-TOKEN", actor.csrf()));
    }

    @Test
    void staffActivationRequiresItsPrivateCodeAndInactiveAccountsCannotSignIn() throws Exception {
        String email = "provisioned@fixture.example";
        String activation = accounts.provisionOfficer(email);
        var guest = anonymousSession();
        passwordLogin(guest, email, FIXTURE_PASSWORD).andExpect(status().isUnauthorized());
        passwordLogin(guest, "retired" + FIXTURE_DOMAIN, FIXTURE_PASSWORD).andExpect(status().isUnauthorized());
        command(guest, "/api/auth/reset-password", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", FIXTURE_PASSWORD, "recoveryCode", activation)))
                .andExpect(status().isOk());
        var signedIn = passwordLogin(guest, email, FIXTURE_PASSWORD).andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) signedIn.getRequest().getSession(false);
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("OFFICER"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get("/api/staff/summary").session(session)).andExpect(status().isOk());
    }

    @Test
    void offlinePasswordProvisioningCreatesAnActiveOfficerAndActivatesAPendingOfficer() throws Exception {
        String newEmail = "direct-officer@example.test";
        String pendingEmail = "pending-officer@example.test";
        String password = "Desk1234";
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accounts.provisionOfficerWithPassword(newEmail, "Desk123"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        accounts.provisionOfficerWithPassword(newEmail, password);
        passwordLogin(anonymousSession(), newEmail, password).andExpect(status().isNoContent());

        String activation = accounts.provisionOfficer(pendingEmail, "Motor");
        var pending = accounts.loadUserByUsername(pendingEmail);
        String recovery = accounts.provisionOfficerWithPassword(pendingEmail, password);
        var active = accounts.loadUserByUsername(pendingEmail);
        org.assertj.core.api.Assertions.assertThat(active.getUsername()).isEqualTo(pending.getUsername());
        org.assertj.core.api.Assertions.assertThat(accounts.roster()).anyMatch(
                officer -> officer.email().equals(pendingEmail) && !officer.activationPending() && "Motor".equals(officer.team()));
        org.assertj.core.api.Assertions.assertThat(recovery).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(activation);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accounts.reset(pendingEmail, activation, "Wrong123"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accounts.provisionOfficerWithPassword(pendingEmail, "Wrong123"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        passwordLogin(anonymousSession(), pendingEmail, password).andExpect(status().isNoContent());
    }

    @Test
    void expiredOfficerActivationCannotSetAPassword() throws Exception {
        String email = "expired@fixture.example";
        String code = accounts.provisionOfficer(email);
        jdbc.sql("update claim_accounts set activation_expires_at = CURRENT_TIMESTAMP - interval '1' day where email = :email")
                .param("email", email).update();
        command(anonymousSession(), "/api/auth/reset-password", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", FIXTURE_PASSWORD, "recoveryCode", code)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void retiredOfficerCannotActAndAReplacementCanContinueAnOpenClaim() throws Exception {
        var claimant = login("claimant");
        var departing = login("departing");
        var replacement = login("officer");
        String id = fileClaim(claimant, "HKD", "115.00");
        String path = "/api/staff/claims/" + id;
        command(departing, path + "/assign", "{}").andExpect(status().isOk());
        command(departing, path + "/request-information", "{\"note\":\"Please send the estimate.\"}")
                .andExpect(status().isOk());
        jdbc.sql("update claim_accounts set enabled = false where account_id = 'departing'").update();
        mvc.perform(get("/api/me").session(departing.session())).andExpect(status().isUnauthorized());

        command(replacement, path + "/assign", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"))
                .andExpect(jsonPath("$.history[1].actor").value("departing" + FIXTURE_DOMAIN));
        command(claimant, "/api/claims/" + id + "/respond", "{\"note\":\"Estimate attached to the incident record.\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"))
                .andExpect(jsonPath("$.officer").isEmpty())
                .andExpect(jsonPath("$.history[1].actor").value("Claims officer"));
        command(replacement, path + "/decision", "{\"outcome\":\"REJECT\",\"note\":\"Outside coverage.\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void loginRateLimitReturnsRetryAfterForRepeatedAttempts() throws Exception {
        var session = anonymousSession();
        for (int attempt = 0; attempt < 10; attempt++) {
            repeatedLogin(session).andExpect(status().isUnauthorized());
        }
        repeatedLogin(session).andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Retry-After", "60"));
    }

    private ResultActions repeatedLogin(Login guest) throws Exception {
        return mvc.perform(post("/api/auth/login").session(guest.session()).header("X-CSRF-TOKEN", guest.csrf())
                .contentType("application/x-www-form-urlencoded").param("email", "invalid@fixture.example")
                .param("password", "incorrect").with(request -> {
                    request.setRemoteAddr("192.0.2.15");
                    return request;
                }));
    }

    @Test
    void claimantCanFileAClaimAndOtherClaimantsCannotReadIt() throws Exception {
        var claimant = login("claimant");
        String id = fileClaim(claimant, "MYR", "1250.00");
        mvc.perform(get("/api/claims/" + id).session(claimant.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.history[0].eventType").value("SUBMITTED"));
        mvc.perform(get("/api/claims/" + id).session(login("claimant2").session()))
                .andExpect(status().isNotFound());
    }

    @Test
    void assignedOfficerReviewsInformationAndSettlesClaim() throws Exception {
        var claimant = login("claimant");
        var officer = login("officer");
        var otherOfficer = login("officer2");
        String id = fileClaim(claimant, "THB", "1250.00");
        String staffClaim = "/api/staff/claims/" + id;
        String request = "{\"note\":\"Provide the repair estimate.\"}";
        String decision = "{\"outcome\":\"SETTLE\",\"approvedAmount\":1100,\"note\":\"Estimate reviewed.\"}";

        command(claimant, staffClaim + "/assign", "{}").andExpect(status().isForbidden());
        command(officer, staffClaim + "/assign", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.officer").value("officer"));
        command(otherOfficer, staffClaim + "/assign", "{}").andExpect(status().isConflict());
        command(otherOfficer, staffClaim + "/request-information", request).andExpect(status().isForbidden());
        command(officer, staffClaim + "/request-information", request).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"));
        command(officer, staffClaim + "/decision", decision).andExpect(status().isConflict());
        command(claimant, "/api/claims/" + id + "/respond", "{\"note\":\"The shop quoted THB 1100.\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));

        command(officer, staffClaim + "/decision", decision).andExpect(status().isOk());
        command(officer, staffClaim + "/decision", decision).andExpect(status().isConflict());
        mvc.perform(get("/api/claims/" + id).session(claimant.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.approvedAmount").value(1100))
                .andExpect(jsonPath("$.history[*].eventType").value(org.hamcrest.Matchers.contains(
                        "SUBMITTED", "ASSIGNED", "INFORMATION_REQUESTED", "INFORMATION_RECEIVED", "SETTLED")));
    }

    @Test
    void closedClaimsStopContributingToExposureAcrossCurrencies() throws Exception {
        var claimant = login("claimant");
        var officer = login("officer");
        String id = fileClaim(claimant, "SGD", "200.00");
        fileClaim(claimant, "SGD", "320.00");
        fileClaim(claimant, "AUD", "900.00");
        mvc.perform(get("/api/staff/summary").session(claimant.session()))
                .andExpect(status().isForbidden());
        assertExposure(officer, "SGD", 520);
        assertExposure(officer, "AUD", 900);

        String staffClaim = "/api/staff/claims/" + id;
        command(officer, staffClaim + "/assign", "{}").andExpect(status().isOk());
        command(officer, staffClaim + "/decision", "{\"outcome\":\"REJECT\",\"note\":\"Outside coverage.\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertExposure(officer, "SGD", 320);
        assertExposure(officer, "AUD", 900);
    }

    @Test
    void rejectsMissingCsrfAndInvalidAmounts() throws Exception {
        var claimant = login("claimant");
        mvc.perform(post("/api/claims").session(claimant.session()))
                .andExpect(status().isForbidden());
        command(claimant, "/api/claims", """
                {"type":"MOTOR","incidentDate":"2025-01-02","description":"Damage",
                "currency":"MYR","estimatedLoss":-1}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.startsWith("estimatedLoss")));
    }

    @Test
    void twoOfficersCannotBothAssignTheSameClaim() throws Exception {
        var claimant = login("claimant");
        var first = login("officer");
        var second = login("officer2");
        String id = fileClaim(claimant, "HKD", "250.00");
        String path = "/api/staff/claims/" + id + "/assign";
        try (var executor = Executors.newFixedThreadPool(2)) {
            var attempts = executor.invokeAll(java.util.List.<Callable<Integer>>of(
                    () -> command(first, path, "{}").andReturn().getResponse().getStatus(),
                    () -> command(second, path, "{}").andReturn().getResponse().getStatus()));
            org.assertj.core.api.Assertions.assertThat(java.util.List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(get("/api/claims/" + id).session(claimant.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.history[*].eventType")
                        .value(org.hamcrest.Matchers.contains("SUBMITTED", "ASSIGNED")));
    }

    @Test
    void emailPinResetRequiresSameSessionConfirmationAndEightCharacters() throws Exception {
        String email = "pin-reset@example.test";
        String route = "/api/auth/password-reset";
        var guest = anonymousSession();
        command(guest, "/api/auth/register", """
                {"email":"pin-reset@example.test","password":"Pass123"}
                """).andExpect(status().isBadRequest());
        var registration = command(guest, "/api/auth/register", """
                {"email":"pin-reset@example.test","password":"Pass1234"}
                """).andExpect(status().isCreated()).andReturn();
        String oldBackup = json.readTree(registration.getResponse().getContentAsString()).get("recoveryCode").asText();
        var oldLogin = passwordLogin(anonymousSession(), email, "Pass1234").andExpect(status().isNoContent()).andReturn();
        var oldSession = (MockHttpSession) oldLogin.getRequest().getSession(false);
        var unrelated = anonymousSession();
        String change = """
                {"password":"Next4321","confirmPassword":"Next4321"}
                """;
        command(guest, route + "/complete", change).andExpect(status().isBadRequest());
        mvc.perform(post(route + "/request").contentType("application/json")
                .content("{\"email\":\"pin-reset@example.test\"}")).andExpect(status().isForbidden());
        command(guest, route + "/request", """
                {"email":"PIN-RESET@example.test"}
                """).andExpect(status().isAccepted());
        command(unrelated, route + "/request", """
                {"email":"missing-account@example.test"}
                """).andExpect(status().isAccepted());
        String pin = mail.awaitPin(email);
        String proof = "{\"pin\":\"" + pin + "\"}";
        command(unrelated, route + "/verify", proof).andExpect(status().isBadRequest());
        command(guest, route + "/verify", proof).andExpect(status().isNoContent());
        command(guest, route + "/verify", proof).andExpect(status().isBadRequest());
        command(unrelated, route + "/complete", change).andExpect(status().isBadRequest());
        command(guest, route + "/complete", """
                {"password":"Next4321","confirmPassword":"Other432"}
                """).andExpect(status().isBadRequest());
        command(guest, route + "/complete", """
                {"password":"Next432","confirmPassword":"Next432"}
                """).andExpect(status().isBadRequest());
        command(guest, route + "/complete", change).andExpect(status().isOk())
                .andExpect(jsonPath("$.recoveryCode").value(org.hamcrest.Matchers.not(oldBackup)));
        command(guest, route + "/complete", change).andExpect(status().isBadRequest());
        command(unrelated, "/api/auth/reset-password", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", "Other432", "recoveryCode", oldBackup))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/me").session(oldSession)).andExpect(status().isUnauthorized());
        passwordLogin(anonymousSession(), email, "Pass1234").andExpect(status().isUnauthorized());
        passwordLogin(anonymousSession(), email, "Next4321").andExpect(status().isNoContent());
    }

    @Test
    void resetPinExpiresAndStopsWorkingAfterFiveIncorrectAttempts() throws Exception {
        String email = "reset-limit" + FIXTURE_DOMAIN;
        String route = "/api/auth/password-reset";
        var guest = anonymousSession();
        String request = json.writeValueAsString(java.util.Map.of("email", email));
        command(guest, route + "/request", request).andExpect(status().isAccepted());
        String expired = mail.awaitPin(email);
        jdbc.sql("""
                update claim_accounts
                set password_reset_expires_at = dateadd('MINUTE', -1, current_timestamp),
                    password_reset_requested_at = dateadd('MINUTE', -2, current_timestamp)
                where email = :email
                """).param("email", email).update();
        command(guest, route + "/verify", json.writeValueAsString(java.util.Map.of("pin", expired)))
                .andExpect(status().isBadRequest());
        mail.last = null;
        command(guest, route + "/request", request).andExpect(status().isAccepted());
        String pin = mail.awaitPin(email);
        String wrongPin = json.writeValueAsString(java.util.Map.of("pin", pin.equals("000000") ? "000001" : "000000"));
        for (int attempt = 0; attempt < 5; attempt++) {
            command(guest, route + "/verify", wrongPin).andExpect(status().isBadRequest());
        }
        command(guest, route + "/verify", json.writeValueAsString(java.util.Map.of("pin", pin)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void newAccountSignsInAndRecoveryRotatesTheCodeAndRevokesAnOldSession() throws Exception {
        var beforeRegistration = anonymousSession();
        String account = "new.claimant@example.test";
        String firstPassword = "initial password 212";
        String nextPassword = "replacement password 328";
        String registration = json.writeValueAsString(java.util.Map.of(
                "email", account.toUpperCase(java.util.Locale.ROOT), "password", firstPassword, "role", "OFFICER"));
        mvc.perform(post("/api/auth/register").contentType("application/json").content(registration))
                .andExpect(status().isForbidden());
        var registered = command(beforeRegistration, "/api/auth/register", registration)
                .andExpect(status().isCreated()).andReturn();
        command(beforeRegistration, "/api/auth/register", json.writeValueAsString(java.util.Map.of(
                "email", account, "password", firstPassword))).andExpect(status().isConflict());
        String code = json.readTree(registered.getResponse().getContentAsString()).get("recoveryCode").asText();
        var authenticated = passwordLogin(beforeRegistration, account, firstPassword)
                .andExpect(status().isNoContent()).andReturn();
        var oldSession = (MockHttpSession) authenticated.getRequest().getSession(false);
        mvc.perform(get("/api/me").session(oldSession)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(account))
                .andExpect(jsonPath("$.role").value("CLAIMANT"));
        mvc.perform(get("/api/staff/claim-amounts").session(oldSession)).andExpect(status().isForbidden());

        var recoverySession = anonymousSession();
        String reset = json.writeValueAsString(java.util.Map.of(
                "email", account, "password", nextPassword, "recoveryCode", code));
        command(recoverySession, "/api/auth/reset-password", json.writeValueAsString(java.util.Map.of(
                "identifier", account, "password", nextPassword, "recoveryCode", code)))
                .andExpect(status().isBadRequest());
        command(recoverySession, "/api/auth/reset-password", reset)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recoveryCode").value(org.hamcrest.Matchers.not(code)));
        command(recoverySession, "/api/auth/reset-password", reset).andExpect(status().isBadRequest());
        mvc.perform(get("/api/me").session(oldSession)).andExpect(status().isUnauthorized());
        passwordLogin(anonymousSession(), account, firstPassword).andExpect(status().isUnauthorized());

        var login = passwordLogin(anonymousSession(), account, nextPassword)
                .andExpect(status().isNoContent()).andReturn();
        var current = (MockHttpSession) login.getRequest().getSession(false);
        var identity = mvc.perform(get("/api/me").session(current)).andExpect(status().isOk()).andReturn();
        String csrf = json.readTree(identity.getResponse().getContentAsString()).get("csrfToken").asText();
        mvc.perform(post("/api/auth/logout").session(current).header("X-CSRF-TOKEN", csrf))
                .andExpect(status().isNoContent());
        assert current.isInvalid();
    }

    @Test
    void signInRequiresTheEmailFieldAndClaimsStillUseTheStableAccountId() throws Exception {
        var guest = anonymousSession();
        mvc.perform(post("/api/auth/login").session(guest.session()).header("X-CSRF-TOKEN", guest.csrf())
                        .contentType("application/x-www-form-urlencoded")
                        .param("username", "claimant" + FIXTURE_DOMAIN).param("password", FIXTURE_PASSWORD))
                .andExpect(status().isUnauthorized());
        passwordLogin(guest, "claimant", FIXTURE_PASSWORD).andExpect(status().isUnauthorized());

        var existingClaimant = login("claimant");
        String existingClaim = fileClaim(existingClaimant, "HKD", "100");
        var signedIn = login("claimant");
        mvc.perform(get("/api/me").session(signedIn.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("claimant"))
                .andExpect(jsonPath("$.email").value("claimant" + FIXTURE_DOMAIN))
                .andExpect(jsonPath("$.username").doesNotExist());
        mvc.perform(get("/api/claims/" + existingClaim).session(signedIn.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(existingClaim));
    }

    @Test
    void amountChartFiltersInclusiveIncidentDatesAndCurrencyAndLinksToClaim() throws Exception {
        var claimant = login("claimant");
        var officer = login("officer");
        fileClaim(claimant, "IDR", "1000.00", "2025-01-01");
        String first = fileClaim(claimant, "IDR", "2000.00", "2025-01-02");
        String second = fileClaim(claimant, "IDR", "4500.00", "2025-01-04");
        fileClaim(claimant, "IDR", "9000.00", "2025-01-05");
        fileClaim(claimant, "MYR", "10000.00", "2025-01-03");

        var chart = get("/api/staff/claim-amounts")
                .param("currency", "IDR").param("from", "2025-01-02").param("through", "2025-01-04");
        mvc.perform(chart.session(officer.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.minimum").value(2000))
                .andExpect(jsonPath("$.maximum").value(4500))
                .andExpect(jsonPath("$.claims[*].id").value(org.hamcrest.Matchers.contains(second, first)));
        mvc.perform(get("/api/claims/" + first).session(officer.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first));
        mvc.perform(get("/api/staff/claim-amounts").param("from", "2025-02-01").param("through", "2025-01-01")
                        .session(officer.session()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/staff/claim-amounts").param("currency", "USD")
                        .session(officer.session()))
                .andExpect(status().isBadRequest());
    }

    private void assertExposure(Login officer, String currency, int amount) throws Exception {
        mvc.perform(get("/api/staff/summary").session(officer.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outstandingExposure[?(@.currency == '%s')].amount".formatted(currency))
                        .value(org.hamcrest.Matchers.contains((double) amount)));
    }

    private Login login(String user) throws Exception {
        var authenticated = passwordLogin(anonymousSession(), user + FIXTURE_DOMAIN, FIXTURE_PASSWORD)
                .andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) authenticated.getRequest().getSession(false);
        var response = mvc.perform(get("/api/me").session(session)).andExpect(status().isOk()).andReturn();
        return new Login(session, json.readTree(response.getResponse().getContentAsString()).get("csrfToken").asText());
    }

    private String fileClaim(Login claimant, String currency, String estimate) throws Exception {
        return fileClaim(claimant, currency, estimate, "2025-01-02");
    }

    private String fileClaim(Login claimant, String currency, String estimate, String date) throws Exception {
        var response = command(claimant, "/api/claims", """
                {"type":"MOTOR","incidentDate":"%s","description":"Rear bumper damaged",
                "currency":"%s","estimatedLoss":%s}
                """.formatted(date, currency, estimate)).andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).get("id").asText();
    }

    private ResultActions command(Login credentials, String url, String payload) throws Exception {
        var request = post(url).session(credentials.session())
                .header("X-CSRF-TOKEN", credentials.csrf()).contentType("application/json").content(payload);
        return mvc.perform(request);
    }

    private Login anonymousSession() throws Exception {
        var response = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        String csrf = json.readTree(response.getResponse().getContentAsString()).get("csrfToken").asText();
        return new Login((MockHttpSession) response.getRequest().getSession(false), csrf);
    }

    private ResultActions passwordLogin(Login credentials, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").session(credentials.session()).header("X-CSRF-TOKEN", credentials.csrf())
                .contentType("application/x-www-form-urlencoded").param("email", email).param("password", password));
    }

    private record Login(MockHttpSession session, String csrf) {}
}
