package claims;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.Locale;
import java.util.UUID;

@Component
class StripeSandbox {
    private final String secret;
    private final RestClient client;

    @Autowired
    StripeSandbox(@Value("${claims.stripe.test-secret:}") String secret) {
        this(secret, defaultClient());
    }

    StripeSandbox(String secret, RestClient client) {
        this.secret = secret;
        if (!secret.isBlank() && !available()) {
            throw new IllegalArgumentException("Claims Desk accepts only a Stripe test key.");
        }
        this.client = client;
    }

    private static RestClient defaultClient() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().baseUrl("https://api.stripe.com").requestFactory(factory).build();
    }

    boolean available() {
        return secret.startsWith("sk_test_") || secret.startsWith("rk_test_");
    }

    String transfer(UUID claim, String destination, BigDecimal amount, String currency) {
        if (!available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Stripe sandbox is not configured.");
        }
        String lowercase = currency.toLowerCase(Locale.ROOT);
        long minor = amount.movePointRight(Currency.getInstance(currency).getDefaultFractionDigits()).longValueExact();
        var form = new LinkedMultiValueMap<String, String>();
        form.add("amount", Long.toString(minor));
        form.add("currency", lowercase);
        form.add("destination", destination);
        form.add("transfer_group", "claim-" + claim);
        try {
            JsonNode result = client.post().uri("/v1/transfers")
                    .headers(headers -> headers.setBearerAuth(secret))
                    .header("Idempotency-Key", "claims-sandbox-" + claim)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
            if (result != null && result.path("livemode").isBoolean() && !result.path("livemode").asBoolean()
                    && result.path("amount").asLong() == minor && lowercase.equals(result.path("currency").asText())
                    && destination.equals(result.path("destination").asText()) && result.path("id").asText().startsWith("tr_")) {
                return result.path("id").asText();
            }
        } catch (RestClientException failure) {
            throw unavailable();
        }
        throw unavailable();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "The sandbox transfer was not confirmed. Retry with the same destination.");
    }
}
