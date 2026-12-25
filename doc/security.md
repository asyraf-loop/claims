# Security verification

The application uses OWASP's authentication, session management, CSRF, and password recovery guidance as a baseline for the controls below. The tests exercise this local installation.

| Control | Implementation |
| --- | --- |
| Identity and authorization | Session authentication, password hashes through Spring Security, role checks on staff endpoints, server-side ownership and assignee checks, and claimant-only self-registration |
| Officer activation | Local non-web provisioning command, an owner-only activation file, a 24-hour activation window, and a single-use activation code |
| Recovery | Queued email delivery with the same response for known and unknown accounts. PINs expire after 10 minutes and allow five incorrect attempts. A verified PIN is consumed and grants a separate, single-use reset permission for the same browser session. Password changes revoke prior sessions and rotate the backup recovery code. |
| Sessions and requests | Form login, session fixation protection, HttpOnly and SameSite cookies, cookie-only session tracking, CSRF checks on writes, server-side logout, and generic credential errors |
| Request limits | In-process limits for login, registration, and reset requests. Limits use direct source addresses with an added account-level login budget |
| Browser controls | Content Security Policy and framing restrictions on the local Angular server, API response security headers, and Angular escaping of submitted text |
| Claim evidence | File extension and byte signature allowlists, size and count limits, CSRF checks, storage outside the web root, and authorization on upload and forced download |
| Account assurance | Expiring, one-use email verification tokens. Officers can enroll a time-based authenticator, with replay protection, throttled attempts, encrypted secrets, and a new session ID after verification. |
| Staff and payments | Staff administrators have explicit permissions for invitations, deactivation, assignment, policy creation, and payment recording. The Stripe adapter accepts test keys and test responses only. |

For shared deployment, enforce HTTPS, enable `CLAIMS_SECURE_COOKIES=true`, and apply the browser headers at the production frontend. Terminate TLS and enforce shared rate limits at a trusted ingress. The local process limits reset when it restarts and cannot distinguish clients that share a proxy address. Configure authenticated SMTP over TLS, require verified email and officer MFA, and store the MFA encryption key separately from the database. Team labels support roster administration. Real deployments still need authorization boundaries by team or market.

The evidence controls check file format and access. For real claims, add a malware-scanning and quarantine step before officers can download attachments, and apply the organization's retention and storage policies. [OWASP File Upload Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html)

The local password minimum is 8 characters. For deployments that follow NIST SP 800-63B-4, use at least 15 characters wherever the password is the sole authentication factor. [NIST authentication guidance](https://pages.nist.gov/800-63-4/sp800-63b.html)

Use the integrated Spring tests for role and ownership enforcement, rejected unauthenticated requests, CSRF, session invalidation, activation expiry, recovery rotation, throttling, and concurrent claim assignment.

The security review found advisories in the previous Angular and Spring dependencies. After upgrading, the full npm audit reported zero advisories. The latest OSV check reported zero advisories across 83 packaged Maven coordinates. Advisory scans describe known issues at the time they ran.

- [OWASP Authentication Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html)
- [OWASP Session Management Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)
- [OWASP CSRF Prevention Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)
- [OWASP Forgot Password Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html)
- [OWASP Multifactor Authentication Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html)
