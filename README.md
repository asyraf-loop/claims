# Claims Desk

Claims Desk is a local application for motor and property claims. Claimants report incidents, submit evidence when they file or respond to information requests, and track decisions. Officers manage the queue, assess claims, and track outstanding exposure.

| Workspace | Features |
| --- | --- |
| Claimant | File or update a claim with evidence, link an owned policy, read claim notifications, track the decision and recorded payment, and verify an email address. |
| Officer | Review an action queue, download evidence, see coverage terms, record decisions, and report team assignment times, decision times, and open-claim age. |
| Staff administrator | Invite and deactivate officers, manage team labels, reassign open claims, add claimant policies, and record external payments or run Stripe test transfers. |

The [technology stack guide](doc/technology-stack.md) explains what the app uses, where each part lives, and how the components fit together.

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
| Claims officer | Sign in with your email after setting a password from an invitation or through local provisioning. |
| Staff administrator | Sign in as an officer who has been granted staff administration access. |

Use your email and password to sign in. New passwords need at least 8 characters. To reset a password, select **Forgot password?**, enter your email, then enter the six-digit PIN sent to that address. Confirm your new password and sign in again. When SMTP is unavailable, **Use a recovery code** accepts the backup code you saved after registration, activation, or a previous reset.

### First officer on a new installation

Provision the account from WSL or Linux. Run the command before starting the backend, or stop the backend first so it releases the H2 database file.

To set the password yourself, run this in an interactive terminal:

```bash
cd backend
mvn package
java -jar target/claims-0.1.0.jar \
  --spring.profiles.active=account-admin \
  --officer-email=officer@claims.example \
  --prompt-officer-password
```

Enter and confirm the password at the hidden prompts. Save the recovery code shown. A new or pending officer can then sign in directly. For an officer who already has a password, use **Forgot password?**.

To issue a code so someone else can choose their own password, use the activation file:

```bash
cd backend
mvn package
java -jar target/claims-0.1.0.jar \
  --spring.profiles.active=account-admin \
  --officer-email=officer@claims.example \
  --activation-file=data/officer-activation.txt
```

The provisioning command writes a one-time activation code to an owner-only file. The code expires after 24 hours. Start the backend, open the [officer activation page](http://127.0.0.1:4200/#activate-officer), enter `officer@claims.example` and the code, then set your password. Save the replacement recovery code privately and remove the activation file after use.

Use the activation code from the current provisioning run. Once you set a password, sign in with your email and password.

Grant staff administration to an existing officer from the same directory and with the backend stopped:

```bash
java -jar target/claims-0.1.0.jar \
  --spring.profiles.active=account-admin \
  --grant-staff-admin=officer@claims.example
```

The officer signs in again to see **Staff administration**.

### Invite and activate an officer

1. As a staff administrator, open **Staff administration**, enter the new officer's email and optional team, and select **Create invitation**.
2. Copy the activation link and code displayed in the app and share them privately with the officer. Invitations are shared manually. SMTP delivers password reset PINs and email verification codes.
3. The officer opens the link, enters their email and code, and sets a password of at least eight characters. The code is single-use and expires after 24 hours.
4. The officer saves the recovery code shown and returns to the main sign-in screen. An officer whose password was set with `--prompt-officer-password` can sign in directly.

## Walk through a claim

The [business rules guide](doc/business-rules.md) includes the claim lifecycle, dashboard rules, a short interview demo, and a flowchart for each feature.

1. As a claimant, report a motor incident with an estimated loss of MYR 1,250 and optionally attach evidence. If staff has added a policy for you, you can select it when filing.
2. As an officer, open **Overview** to see the status counts and outstanding exposure. Open **Needs my action**, pick the incident from **Unassigned claims**, assign it to yourself, and request a repair estimate.
3. As the claimant, open the request from **Notifications**, select **Provide information**, and attach a synthetic repair estimate as a PDF, PNG, or JPEG up to 5 MB. You can also send a text-only response.
4. As the officer, select the incident under **New replies on my claims** to jump to the reply in **Claim history**. Download the estimate, then settle the claim for MYR 1,100 or record a rejection. The claim leaves the action queue and its estimated loss drops out of outstanding exposure.
5. As the claimant, open the decision notification. The claim detail shows its history and payment status.

**Claims queue** supports search by reference, type, or description and filtering by status. **Claim amounts** compares estimated losses by currency and incident-date range. The date endpoints are inclusive. Select a bar to open that claim. The chart includes any matching claim, while outstanding exposure sums open claims only, separately by currency.

**Needs my action** lists each group's oldest items first. Unassigned claims leave when an officer picks them up. Claimant replies remain in the assigned officer's queue until that officer asks for more information or records a decision.

**Team performance** reports time to first assignment, time to decision, and the current age of open claims for the selected filing-date range. A linked policy checks incident date, claim type, currency, deductible, and limit. The officer cannot approve a settlement above the calculated maximum.

## Configure account verification and payments

- **Email verification and password reset.** Set `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, the SMTP credentials required by your provider, and `CLAIMS_MAIL_FROM`. These settings also deliver password reset PINs. In **Account security**, request a verification code and enter it while signed in. Set `CLAIMS_REQUIRE_VERIFIED_EMAIL=true` to require verification before using the app.
- **Officer MFA.** Set `CLAIMS_MFA_KEY` to a Base64-encoded 32-byte secret from your secret store. Locally the app can also read it from `backend/data/mfa.key` with owner-only permissions. Officers enroll a time-based authenticator in **Account security**. Once enrolled, every new session requires an authenticator code. Set `CLAIMS_REQUIRE_OFFICER_MFA=true` to require enrollment and the second factor for all officers. A trusted operator can reset an officer's lost authenticator with the offline `account-admin` profile and `--reset-officer-mfa=<email>`.
- **Settlement payments.** Staff administrators can record the amount, date, and reference of a payment already issued by their finance system. Set `CLAIMS_STRIPE_TEST_SECRET` to a Stripe test key to exercise a test transfer to a Stripe Connect test account. Stripe test transfers are labelled separately from real payment records. Live bank disbursements require an approved payment provider and a separate integration. [Stripe transfers](https://docs.stripe.com/api/transfers/create)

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
| `POST /api/auth/password-reset/request`, `POST /api/auth/password-reset/verify`, `POST /api/auth/password-reset/complete` | Request an email PIN, verify it, and set a new password from the same browser session |
| `POST /api/auth/reset-password` | Activate an officer account or reset a password with a recovery code |
| `GET /api/auth/security` | Read email verification and authenticator requirements for the signed-in account |
| `POST /api/auth/email/send`, `POST /api/auth/email/verify` | Request and redeem a one-time email verification code |
| `POST /api/auth/mfa/setup`, `POST /api/auth/mfa/enroll`, `POST /api/auth/mfa/challenge` | Set up an officer authenticator and verify a sign-in |
| `GET /api/me` | Read the signed-in identity, role, and current CSRF token |
| `GET /api/claims`, `GET /api/claims/{id}` | List visible claims or open one with its history |
| `POST /api/claims` | Report an incident with a JSON body or multipart `claim` (JSON) and `evidence` parts |
| `POST /api/claims/{id}/respond` | Respond with JSON text or multipart `note` and `evidence` fields |
| `GET /api/claims/{id}/evidence/{evidenceId}` | Download a claim attachment as the claimant or an officer |
| `POST /api/staff/claims/{id}/assign` | Assign a claim to the signed-in officer |
| `POST /api/staff/claims/{id}/request-information` | Ask the claimant for more information |
| `POST /api/staff/claims/{id}/decision` | Settle or reject a claim |
| `GET /api/staff/summary`, `GET /api/staff/claim-amounts` | Read workload and exposure totals or filter estimated losses by currency and date |
| `GET /api/staff/needs-action` | List replies assigned to the current officer and unassigned claims, oldest first |
| `GET /api/staff/performance` | Report assignment and decision times and open-claim age |
| `GET /api/notifications`, `POST /api/notifications/{id}/read` | View or acknowledge claimant notifications |
| `GET /api/policies`, `POST /api/admin/policies` | List the claimant's policies or create a policy as a staff administrator |
| `GET /api/admin/officers`, `POST /api/admin/officers` | View the roster or create an officer invitation |
| `POST /api/admin/claims/{id}/payout/external`, `POST /api/admin/claims/{id}/payout/sandbox` | Record an external payment or make a test transfer |

To sign in through the API, get a token from `GET /api/auth/csrf`. Send the session cookie and the token in the `X-CSRF-TOKEN` header with the URL-encoded `email` and `password`. After sign-in, get the new CSRF token from `GET /api/me` before making authenticated writes.

## Verify

Run from the repository root after installing the frontend dependencies.

```bash
mvn -f backend/pom.xml test
npm --prefix frontend run build
```

The Spring integration suite uses an isolated database and covers email-only access, claim ownership, officer authorization, CSRF, recovery, concurrent assignment, state transitions, and exposure totals. The Angular build checks templates and produces the application bundle.

The [scope](doc/scope.md) records the assessment boundaries. The [security notes](doc/security.md) describe the controls checked locally and what shared deployment requires. The [AI working journal](doc/ai-working-journal.md) records the main decisions and verification.
