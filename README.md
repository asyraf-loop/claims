# Claims desk

A local assessment app for filing, reviewing, and deciding motor and property claims. One Angular app serves claimants and claims officers.

## Run locally

Use Java 21, Maven 3.9, and Node.js 24 with npm. Start the backend and frontend in separate terminals from the repository root.

```bash
cd backend
mvn spring-boot:run
```

```bash
cd frontend
npm ci
npm start
```

Open [http://127.0.0.1:4200](http://127.0.0.1:4200). The first startup downloads dependencies and runs the Flyway migration. The backend binds to loopback on port 8080. The Angular development server proxies `/api` to that port. H2 stores demo claims in `backend/data/` so they survive a restart.

Sign in with an email and password or use the two demo shortcuts. The seeded email addresses are `claimant@example.test`, `claimant2@example.test`, `officer@example.test`, and `officer2@example.test`. All four use `claims-demo`. Use synthetic claims only.

**Create an account** registers a claimant and displays a recovery code once. Save it privately. **Forgot password?** accepts that code and replaces it with a new one. Resetting a password invalidates old sessions. The seeded demo accounts use fixed local credentials and do not have recovery codes.

Accounts created before the email update can use **Use existing username** to sign in and add an email address. The existing claims stay under that account. Email ownership verification is outside this local demo, and password recovery still uses the saved code.

## Walk through a claim

1. Sign in as a claimant and report a motor incident with an estimated loss of MYR 1,250.
2. Sign out and continue as an officer. Note the exposure in the staff summary. Open the claim, assign it to yourself, and ask for a repair estimate.
3. Return as the claimant, open the claim, and supply the estimate. The history shows both messages.
4. Return as the officer and settle the claim for MYR 1,100. Its estimated loss drops out of outstanding exposure. Alternatively, record a rejection with a reason.
5. Open the claim as the claimant to see the decision and, for a settlement, the approved amount.

Use **Refresh** when a second browser tab has made a change. Estimates are grouped by currency and report the claimant's stated loss for open claims. They are not actuarial reserves. Settlement records the approved amount and makes no payment.

Open **Dashboard** as an officer to chart estimated claim amounts. Filter by incident date and currency. The dates are inclusive, and blank dates leave that end of the range open. The high and low values cover all matching claims, including closed claims. The chart lists 20 claims per page. Select a bar to open that claim's details in the queue.

## How it works

Spring MVC handles the JSON API. Spring Security authenticates browser sessions and gates routes by role. The database stores password hashes and recovery-code digests. Self-service registration only creates claimant accounts. The service limits claimant queries to the authenticated owner. Only the assigned officer can make review decisions. The domain enforces the workflow and JPA writes the history and claim update in one transaction. Optimistic locking stops simultaneous assignments from both succeeding.

| API | Purpose |
| --- | --- |
| `GET /api/auth/csrf`, `POST /api/auth/login`, `POST /api/auth/logout` | Start a CSRF-protected session, sign in, and sign out |
| `POST /api/auth/register`, `POST /api/auth/reset-password` | Register a claimant or reset a password with a recovery code |
| `POST /api/auth/email` | Add an email to an existing account using its current password |
| `GET /api/me` | Get the signed-in demo identity, role, and CSRF token |
| `GET /api/claims`, `GET /api/claims/{id}` | List visible claims and open a claim with its history |
| `POST /api/claims`, `POST /api/claims/{id}/respond` | File a claim and respond to an information request |
| `POST /api/staff/claims/{id}/{action}` | Assign, request information, or record a decision |
| `GET /api/staff/summary` | Read status counts, open workload by officer, and exposure by currency |
| `GET /api/staff/claim-amounts?currency=MYR&from=2025-01-01&through=2025-03-31` | Read filtered claim estimates and their range |

For session login, fetch `GET /api/auth/csrf` and submit the URL-encoded email in Spring Security's `username` parameter, along with the password, session cookie, and token as `X-CSRF-TOKEN`. Login rotates the session and CSRF token. Use the refreshed token from `GET /api/me` on authenticated writes. Staff action paths are `assign`, `request-information`, and `decision`.

The claims workflow fits in one transaction boundary. REST returns the result of each action, and users can return later to see the persisted state. There is no downstream consumer in the demo. If notifications become an independent workload, a transactional outbox would let a worker publish decision events to Kafka without coupling the API response to broker delivery.

H2 keeps startup independent of Docker and database provisioning. Flyway owns the schema, and Hibernate validates it. For a shared environment I would replace the demo accounts with OIDC, add market and team access controls, and verify database migrations and query plans on the chosen target database. As data volume grows, add pagination to the queue and measure the summary queries before changing how they aggregate.

## Verify

```bash
mvn -f backend/pom.xml test
npm --prefix frontend run build
```

The backend suite runs against an isolated H2 database and covers the HTTP contract, ownership, concurrent assignment, state transitions, validation, CSRF, and exposure. The Angular build checks the production bundle and template types.

For the panel, show the workflow first, then use the tests to explain ownership and concurrency. Discuss why the demo uses one service and what would justify adding Kafka, a production database, or deployment automation.

See the [scope](doc/scope.md) and [AI working journal](doc/ai-working-journal.md).
