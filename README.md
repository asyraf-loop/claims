# Claims Desk

Claims Desk is a local application for motor and property claims. Claimants report incidents, submit evidence when responding to information requests, and track decisions. Officers manage the queue, assess claims, and track outstanding exposure.

## Run locally

Install Java 21, Maven 3.9, and Node.js 24.15 or later in the 24.x line with npm. Run these commands in separate terminals from the repository root.

**Backend**

```bash
cd backend
mvn spring-boot:run
```

**Frontend**

```bash
cd frontend
npm ci
npm start
```

Open [Claims Desk](http://127.0.0.1:4200/). The Angular server forwards API requests to Spring Boot on port 8080. Flyway applies database migrations at startup. The H2 database lives in `backend/data/` and keeps claims between restarts.

## Deploy to a cloud server

See the [deployment guide](doc/deployment.md) for running Claims Desk on an Ubuntu VPS or EC2 instance with Nginx, HTTPS, and systemd.

## Set up accounts

| Role | How to get access |
| --- | --- |
| Claimant | Select **Create an account**, enter an email and password, and save the recovery code shown after registration. |
| Claims officer | Use the email and private activation code supplied by the administrator. Select **Reset password or activate account** to set a password. |

Use your email and password to sign in. If you reset your password using your recovery code, save the replacement code shown on screen.

### First officer on a new installation

Provision the account from WSL or Linux. Run the command before starting the backend, or stop the backend first so it releases the H2 database file.

```bash
cd backend
mvn package
java -jar target/claims-0.1.0.jar \
  --spring.profiles.active=account-admin \
  --officer-email=officer@claims.example \
  --activation-file=data/officer-activation.txt
```

The provisioning command writes a one-time activation code to an owner-only file. The code expires after 24 hours. Start the backend, open **Reset password or activate account**, enter `officer@claims.example` and the code, then set your password. Save the replacement recovery code privately and remove the activation file after use.

If `backend/data/officer-activation.txt` already exists in your local workspace, use the code in that file for first-time activation. If you have already activated the account, sign in with the password you set.

## Walk through a claim

1. As a claimant, report a motor incident with an estimated loss of MYR 1,250.
2. As an officer, open **Overview** to see the status counts and outstanding exposure. Open **Needs my action**, pick the incident from **Unassigned claims**, assign it to yourself, and request a repair estimate.
3. As the claimant, open the claim, select **Provide information**, and attach a synthetic repair estimate as a PDF, PNG, or JPEG up to 5 MB. You can also send a text-only response.
4. As the officer, select the incident under **New replies on my claims** to jump to the reply in **Claim history**. Download the estimate, then settle the claim for MYR 1,100 or record a rejection. The claim leaves the action queue and its estimated loss drops out of outstanding exposure.
5. As the claimant, reopen the claim to see its decision and history.

**Claims queue** supports search by reference, type, or description and filtering by status. **Claim amounts** compares estimated losses by currency and incident-date range. The date endpoints are inclusive. Select a bar to open that claim. The chart includes any matching claim, while outstanding exposure sums open claims only, separately by currency.

**Needs my action** lists each group's oldest items first. Unassigned claims leave when an officer picks them up. Claimant replies remain in the assigned officer's queue until that officer asks for more information or records a decision.

## Architecture

| Layer | Implementation |
| --- | --- |
| Frontend | Angular provides role-specific navigation and calls the REST API. |
| API and authentication | Spring Boot, Spring MVC, and Spring Security handle HTTP requests, email sign-in, browser sessions, CSRF, and role checks. |
| Claims and storage | JPA persists workflow state and history in one transaction. Optimistic locking prevents two officers from successfully claiming the same assignment. H2 stores local data, and Flyway versions the schema. |

Claims reference a stable internal account ID. The backend checks ownership for claimant requests and assignment for officer review actions. REST keeps the workflow in one service and returns the updated state after each action. Kafka would have a role if an independent consumer needed claim events, such as for notifications or reporting.

### API reference

| Request | Purpose |
| --- | --- |
| `GET /api/auth/csrf` | Start a session and get a CSRF token |
| `POST /api/auth/register` | Register a claimant |
| `POST /api/auth/login`, `POST /api/auth/logout` | Sign in by email and end the session |
| `POST /api/auth/reset-password` | Activate an officer account or reset a password with a recovery code |
| `GET /api/me` | Read the signed-in identity, role, and current CSRF token |
| `GET /api/claims`, `GET /api/claims/{id}` | List visible claims or open one with its history |
| `POST /api/claims`, `POST /api/claims/{id}/respond` | Report an incident or respond with JSON text or a multipart `note` and `evidence` |
| `GET /api/claims/{id}/evidence/{evidenceId}` | Download a claim attachment as the claimant or an officer |
| `POST /api/staff/claims/{id}/assign` | Assign a claim to the signed-in officer |
| `POST /api/staff/claims/{id}/request-information` | Ask the claimant for more information |
| `POST /api/staff/claims/{id}/decision` | Settle or reject a claim |
| `GET /api/staff/summary`, `GET /api/staff/claim-amounts` | Read workload and exposure totals or filter estimated losses by currency and date |
| `GET /api/staff/needs-action` | List replies assigned to the current officer and unassigned claims, oldest first |

To sign in through the API, get a token from `GET /api/auth/csrf`. Send the session cookie and the token in the `X-CSRF-TOKEN` header with the URL-encoded `email` and `password`. After sign-in, get the new CSRF token from `GET /api/me` before making authenticated writes.

## Verify

Run from the repository root after installing the frontend dependencies.

```bash
mvn -f backend/pom.xml test
npm --prefix frontend run build
```

The Spring integration suite uses an isolated database and covers email-only access, claim ownership, officer authorization, CSRF, recovery, concurrent assignment, state transitions, and exposure totals. The Angular build checks templates and produces the application bundle.

The [scope](doc/scope.md) records the assessment boundaries. The [security notes](doc/security.md) describe the controls checked locally and what shared deployment requires. The [AI working journal](doc/ai-working-journal.md) records the main decisions and verification.
