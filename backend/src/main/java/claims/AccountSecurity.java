package claims;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AccountSecurity {
    @Bean
    SecurityFilterChain security(HttpSecurity http, Accounts accounts, AccountAssurance assurance, OfficerMfa mfa) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/reset-password",
                                "/api/auth/password-reset/request", "/api/auth/password-reset/verify",
                                "/api/auth/password-reset/complete").permitAll()
                        .requestMatchers("/api/auth/mfa/**").hasRole("OFFICER")
                        .requestMatchers("/api/admin/**").hasRole("STAFF_ADMIN")
                        .requestMatchers("/api/staff/**").hasRole("OFFICER")
                        .requestMatchers("/api/notifications", "/api/notifications/**", "/api/policies").hasRole("CLAIMANT")
                        .requestMatchers(HttpMethod.POST, "/api/claims", "/api/claims/*/respond").hasRole("CLAIMANT")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .requestCache(cache -> cache.disable())
                .formLogin(login -> login.loginProcessingUrl("/api/auth/login")
                        .usernameParameter("email")
                        .successHandler((request, response, user) -> {
                            mfa.clearSession(request.getSession(false));
                            response.setStatus(204);
                        })
                        .failureHandler((request, response, failure) -> response.setStatus(401)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) -> response.setStatus(401)))
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, user) -> response.setStatus(204)))
                .headers(headers -> headers.contentTypeOptions(options -> {})
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .addFilterAfter(new AuthAttemptLimit(Clock.systemUTC()), CsrfFilter.class)
                .addFilterBefore(new CredentialVersionFilter(accounts, assurance), AuthorizationFilter.class)
                .build();
    }

    private static final class CredentialVersionFilter extends OncePerRequestFilter {
        private final Accounts accounts;
        private final AccountAssurance assurance;

        private CredentialVersionFilter(Accounts accounts, AccountAssurance assurance) {
            this.accounts = accounts;
            this.assurance = assurance;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (request.getSession(false) != null && authentication != null
                    && authentication.getPrincipal() instanceof Accounts.AccountUser principal
                    && !accounts.isCurrent(principal)) {
                request.getSession(false).invalidate();
                SecurityContextHolder.clearContext();
                response.setStatus(401);
                return;
            }
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (authentication != null && authentication.getPrincipal() instanceof Accounts.AccountUser
                    && !path.equals("/api/me") && !path.startsWith("/api/auth/")
                    && assurance.state(authentication, request.getSession(false)).accessPending()) {
                response.setStatus(403);
                return;
            }
            chain.doFilter(request, response);
        }
    }
}
