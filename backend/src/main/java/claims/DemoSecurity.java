package claims;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class DemoSecurity {
    @Bean
    InMemoryUserDetailsManager demoUsers() {
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        String password = encoder.encode("claims-demo");
        return new InMemoryUserDetailsManager(
                User.withUsername("claimant").password(password).roles("CLAIMANT").build(),
                User.withUsername("claimant2").password(password).roles("CLAIMANT").build(),
                User.withUsername("officer").password(password).roles("OFFICER").build(),
                User.withUsername("officer2").password(password).roles("OFFICER").build());
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/staff/**").hasRole("OFFICER")
                        .requestMatchers(HttpMethod.POST, "/api/claims", "/api/claims/*/respond").hasRole("CLAIMANT")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .build();
    }
}
