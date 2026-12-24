package claims;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class StripeSandboxTest {
    @Test
    void sendsMatchingTestTransferAndUsesTheClaimAsIdempotencyKey() {
        var builder = RestClient.builder().baseUrl("https://api.stripe.com");
        var server = MockRestServiceServer.bindTo(builder).build();
        var claim = UUID.randomUUID();
        server.expect(requestTo("https://api.stripe.com/v1/transfers")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "claims-sandbox-" + claim))
                .andExpect(content().string(containsString("amount=12345")))
                .andExpect(content().string(containsString("currency=myr")))
                .andExpect(content().string(containsString("destination=acct_fixture")))
                .andRespond(withSuccess("""
                        {"id":"tr_fixture","livemode":false,"amount":12345,"currency":"myr","destination":"acct_fixture"}
                        """, MediaType.APPLICATION_JSON));
        assertThat(new StripeSandbox("sk_test_fixture", builder.build())
                .transfer(claim, "acct_fixture", new BigDecimal("123.45"), "MYR")).isEqualTo("tr_fixture");
        server.verify();
    }

    @Test
    void refusesLiveConfigurationAndLiveProviderResponses() {
        assertThatThrownBy(() -> new StripeSandbox("sk_live_fixture", RestClient.create()))
                .isInstanceOf(IllegalArgumentException.class);
        var builder = RestClient.builder().baseUrl("https://api.stripe.com");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.stripe.com/v1/transfers"))
                .andRespond(withSuccess("""
                        {"id":"tr_fixture","livemode":true,"amount":12345,"currency":"myr","destination":"acct_fixture"}
                        """, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> new StripeSandbox("sk_test_fixture", builder.build())
                .transfer(UUID.randomUUID(), "acct_fixture", new BigDecimal("123.45"), "MYR"))
                .isInstanceOf(ResponseStatusException.class);
        server.verify();
    }
}
