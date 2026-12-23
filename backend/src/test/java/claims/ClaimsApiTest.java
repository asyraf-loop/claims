package claims;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Base64;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:claims-test;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class ClaimsApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwords;

    @Test
    void anonymousRequestsCannotReadClaims() throws Exception {
        mvc.perform(get("/api/claims")).andExpect(status().isUnauthorized());
    }

    @Test
    void claimantCanFileAClaimAndOtherClaimantsCannotReadIt() throws Exception {
        var claimant = login("claimant");
        String id = fileClaim(claimant, "MYR", "1250.00");
        mvc.perform(get("/api/claims/" + id).header("Authorization", claimant.authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.history[0].eventType").value("SUBMITTED"));
        mvc.perform(get("/api/claims/" + id).header("Authorization", authorization("claimant2")))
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
        mvc.perform(get("/api/claims/" + id).header("Authorization", claimant.authorization()))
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
        mvc.perform(get("/api/staff/summary").header("Authorization", claimant.authorization()))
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
        mvc.perform(post("/api/claims").header("Authorization", claimant.authorization()))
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
        mvc.perform(get("/api/claims/" + id).header("Authorization", claimant.authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.history[*].eventType")
                        .value(org.hamcrest.Matchers.contains("SUBMITTED", "ASSIGNED")));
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
                "identifier", account, "password", nextPassword, "recoveryCode", code));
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
    void linkingAnEmailPreservesTheLegacyAccountAndItsClaims() throws Exception {
        String legacyId = "legacy.claimant";
        String password = "legacy password 217";
        String email = "legacy.claimant@example.test";
        jdbc.sql("insert into claim_accounts (username, password_hash, role) values (:id, :password, 'CLAIMANT')")
                .param("id", legacyId).param("password", passwords.encode(password)).update();

        var login = passwordLogin(anonymousSession(), legacyId, password)
                .andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        var identity = mvc.perform(get("/api/me").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(legacyId))
                .andExpect(jsonPath("$.email").isEmpty()).andReturn();
        String csrf = json.readTree(identity.getResponse().getContentAsString()).get("csrfToken").asText();
        var credentials = new Login(null, session, csrf);
        String id = fileClaim(credentials, "HKD", "100");
        command(credentials, "/api/auth/email", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", "invalid password"))).andExpect(status().isBadRequest());
        command(credentials, "/api/auth/email", json.writeValueAsString(java.util.Map.of(
                "email", email, "password", password))).andExpect(status().isNoContent());

        passwordLogin(anonymousSession(), legacyId, password).andExpect(status().isUnauthorized());
        var emailLogin = passwordLogin(anonymousSession(), email, password)
                .andExpect(status().isNoContent()).andReturn();
        mvc.perform(get("/api/claims/" + id).session((MockHttpSession) emailLogin.getRequest().getSession(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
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
        mvc.perform(chart.header("Authorization", officer.authorization())).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.minimum").value(2000))
                .andExpect(jsonPath("$.maximum").value(4500))
                .andExpect(jsonPath("$.claims[*].id").value(org.hamcrest.Matchers.contains(second, first)));
        mvc.perform(get("/api/claims/" + first).header("Authorization", officer.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first));
        mvc.perform(get("/api/staff/claim-amounts").param("from", "2025-02-01").param("through", "2025-01-01")
                        .header("Authorization", officer.authorization()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/staff/claim-amounts").param("currency", "USD")
                        .header("Authorization", officer.authorization()))
                .andExpect(status().isBadRequest());
    }

    private void assertExposure(Login officer, String currency, int amount) throws Exception {
        mvc.perform(get("/api/staff/summary").header("Authorization", officer.authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outstandingExposure[?(@.currency == '%s')].amount".formatted(currency))
                        .value(org.hamcrest.Matchers.contains((double) amount)));
    }

    private Login login(String user) throws Exception {
        var response = mvc.perform(get("/api/me").header("Authorization", authorization(user)))
                .andExpect(status().isOk()).andReturn();
        return new Login(authorization(user), (MockHttpSession) response.getRequest().getSession(false),
                json.readTree(response.getResponse().getContentAsString()).get("csrfToken").asText());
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
        if (credentials.authorization() != null) request.header("Authorization", credentials.authorization());
        return mvc.perform(request);
    }

    private Login anonymousSession() throws Exception {
        var response = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        String csrf = json.readTree(response.getResponse().getContentAsString()).get("csrfToken").asText();
        return new Login(null, (MockHttpSession) response.getRequest().getSession(false), csrf);
    }

    private ResultActions passwordLogin(Login credentials, String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").session(credentials.session()).header("X-CSRF-TOKEN", credentials.csrf())
                .contentType("application/x-www-form-urlencoded").param("username", username).param("password", password));
    }

    private static String authorization(String user) {
        return "Basic " + Base64.getEncoder().encodeToString((user + "@example.test:claims-demo").getBytes(UTF_8));
    }

    private record Login(String authorization, MockHttpSession session, String csrf) {}
}
