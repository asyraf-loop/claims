package claims;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class AuthAttemptLimit extends OncePerRequestFilter {
    private static final String LOGIN = "/api/auth/login";
    private static final String REGISTER = "/api/auth/register";
    private static final String RESET = "/api/auth/reset-password";
    private static final int MAX_TRACKED_KEYS = 4096;
    private static final long WINDOW_SECONDS = 60;

    private final Clock clock;
    private final Map<Key, Window> attempts = new HashMap<>();

    AuthAttemptLimit(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        if (path.isEmpty()) {
            path = request.getRequestURI().substring(request.getContextPath().length());
        }
        if ("POST".equals(request.getMethod()) && isAccountEntry(path)
                && !allowAttempt(path, request.getRemoteAddr(), request.getParameter("email"))) {
            response.setHeader("Retry-After", Long.toString(WINDOW_SECONDS));
            response.setStatus(429);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isAccountEntry(String path) {
        return LOGIN.equals(path) || REGISTER.equals(path) || RESET.equals(path)
                || path.startsWith("/api/auth/password-reset/")
                || path.startsWith("/api/auth/mfa/") || path.startsWith("/api/auth/email/");
    }

    private synchronized boolean allowAttempt(String path, String address, String email) {
        long now = clock.instant().getEpochSecond();
        var source = new Key(path, address, "");
        if (!usePermit(source, LOGIN.equals(path) ? 60 : 15, now)) {
            return false;
        }
        if (path.startsWith("/api/auth/mfa/") || path.startsWith("/api/auth/email/")) {
            var user = SecurityContextHolder.getContext().getAuthentication();
            return user == null || usePermit(new Key(path, "", user.getName()), 8, now);
        }
        if (!LOGIN.equals(path) || email == null || email.length() > 254) return true;
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        return usePermit(new Key(path, address, normalized), 10, now)
                && usePermit(new Key(path, "", normalized), 25, now);
    }

    private boolean usePermit(Key key, int limit, long now) {
        Window current = attempts.get(key);
        if (current == null || current.expiresAt() <= now) {
            if (attempts.size() >= MAX_TRACKED_KEYS) {
                attempts.values().removeIf(window -> window.expiresAt() <= now);
                if (attempts.size() >= MAX_TRACKED_KEYS) return false;
            }
            attempts.put(key, new Window(1, now + WINDOW_SECONDS));
            return true;
        }
        if (current.count() >= limit) return false;
        attempts.put(key, new Window(current.count() + 1, current.expiresAt()));
        return true;
    }

    private record Key(String path, String address, String email) {}
    private record Window(int count, long expiresAt) {}
}
