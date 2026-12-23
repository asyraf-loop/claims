# Claims desk

A local assessment app for filing, reviewing, and deciding motor and property claims. One Angular app serves claimants and claims officers.

## Run locally

Use Java 21, Maven 3.9, and Node.js 24.15 or later within the 24.x line with npm. Start the backend and frontend in separate terminals from the repository root.

```bash
cd backend
mvn spring-boot:run
```

```bash
cd frontend
npm ci
npm start
```

Open [http://127.0.0.1:4200](http://127.0.0.1:4200). The first startup downloads dependencies and runs the Flyway migration. The backend binds to loopback on port 8080. The Angular development server proxies `/api` to that port. H2 stores claims in `backend/data/` so they survive a restart.

## Accounts

Claimants use **Create an account** and sign in with email and password. Save the recovery code shown at registration. **Reset password or activate account** accepts that code and issues a new one when you set a password.

For the local workspace, the recommended first officer address is **`officer@claims.example`**. If it has already been provisioned, open the private activation file at `backend/data/officer-activation.txt`, choose **Reset password or activate account**, and set your password. The activation code expires after 24 hours or on first use. Save the replacement recovery code privately. Remove the activation file after use.

For a fresh checkout, stop the running backend so it releases the file database. From WSL or Linux, build and provision the officer as follows.

```bash
cd backend
mvn package
java -jar target/claims-0.1.0.jar \
  --spring.profiles.active=account-admin \
  --officer-email=officer@claims.example \
  --activation-file=data/officer-activation.txt
```

The command runs without HTTP and creates the private file with owner-only permissions. Restart the backend after provisioning. Public registration creates claimant accounts. The administrator supplies first-time officer access privately.

Pre-existing claimant accounts with a personal username can use **Use existing username**, sign in, and add an email address with their current password. Existing claims stay linked. The former shared sign-ins have been retired, and their claim records remain available to officers. An officer can take over an open claim when its previous assignee is inactive.

## Walk through a claim

1. Create a claimant account and report a motor incident with an estimated loss of MYR 1,250.
2. Sign in as an officer. Review the numeric cards and recent incidents on **Overview**, then pick up the claim and ask for a repair estimate.
3. Return as the claimant and provide the estimate. The history records the request and response.
4. Return as the officer and settle for MYR 1,100, or reject the claim with a reason. The estimated loss drops out of outstanding exposure.
5. Reopen the claim as the claimant to see the decision.

**Claims queue** supports search by reference, type, or description and filtering by status. **Claim amounts** compares estimates by currency and inclusive incident-date range. Its high and low figures cover all matching claims, including closed claims. Select a bar to open the claim. The office overview's exposure figures cover open claims and use the claimant's stated estimate. Settlement records the approved amount.

## How it works

Spring MVC handles the JSON API. Spring Security authenticates browser sessions and gates routes by role. The database stores password hashes and recovery-code digests. Self-service registration only creates claimant accounts. The service limits claimant queries to the authenticated owner. Only the assigned officer can make review decisions. The domain enforces the workflow and JPA writes the history and claim update in one transaction. Optimistic locking stops simultaneous assignments from both succeeding.

| API | Purpose |
| --- | --- |
| `GET /api/auth/csrf`, `POST /api/auth/login`, `POST /api/auth/logout` | Start a CSRF-protected session, sign in, and sign out |
| `POST /api/auth/register`, `POST /api/auth/reset-password` | Register a claimant or reset a password with a recovery code |
| `POST /api/auth/email` | Add an email to an existing account using its current password |
| `GET /api/me` | Get the signed-in identity, role, and CSRF token |
| `GET /api/claims`, `GET /api/claims/{id}` | List visible claims and open a claim with its history |
| `POST /api/claims`, `POST /api/claims/{id}/respond` | File a claim and respond to an information request |
| `POST /api/staff/claims/{id}/{action}` | Assign, request information, or record a decision |
| `GET /api/staff/summary` | Read status counts, open workload by officer, and exposure by currency |
| `GET /api/staff/claim-amounts?currency=MYR&from=2025-01-01&through=2025-03-31` | Read filtered claim estimates and their range |

For session login, fetch `GET /api/auth/csrf` and submit the URL-encoded email in Spring Security's `username` parameter, along with the password, session cookie, and token as `X-CSRF-TOKEN`. Login rotates the session and CSRF token. Use the refreshed token from `GET /api/me` on authenticated writes. Staff action paths are `assign`, `request-information`, and `decision`.

The claims workflow fits in one transaction boundary. REST returns the result of each action, and users can return later to see the persisted state. If notifications become an independent workload, a transactional outbox would let a worker publish decision events to Kafka without coupling the API response to broker delivery.

H2 keeps startup independent of Docker and database provisioning. Flyway owns the schema, and Hibernate validates it. Shared deployment should integrate an organizational identity provider and MFA, enforce market and team access, and verify database migrations and query plans on the target database. As data volume grows, add pagination to the queue and measure the summary queries before changing how they aggregate.

## Verify

```bash
mvn -f backend/pom.xml test
npm --prefix frontend run build
```

The backend suite runs against an isolated H2 database and covers the HTTP contract, ownership, concurrent assignment, state transitions, validation, CSRF, and exposure. The Angular build checks the production bundle and template types.

For the panel, show the workflow first, then use the tests to explain ownership and concurrency. Discuss why the app uses one service and what would justify adding Kafka, a production database, or deployment automation.

See the [scope](doc/scope.md), [security verification](doc/security.md), and [AI working journal](doc/ai-working-journal.md).
