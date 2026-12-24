# AI working journal

## Requirements review

- **Prompt.** Review the take-home assessment against the job description and use project skills to keep the work focused.
- **Evidence.** The assessment targets two to three hours, caps work at five hours, and puts the backend first. It requires Angular for the shared UI and permits Java or C# on the backend. The job description emphasizes Java, Spring Boot, JPA, Kafka, Angular, and spec-driven development.
- **AI proposal.** Build one Spring Boot service with one complete claims workflow, cover its business rules with integration tests, and use the remaining time for a thin Angular UI. Use REST for commands and queries. Consider Kafka for one asynchronous decision event if the core workflow is already verified.
- **Trade-off raised by AI.** A split into services would introduce network and data-consistency work before the demo proves the claims flow. Docker was unavailable in the workspace, so a broker or SQL Server would need separate setup. An embedded database is the proposed local default.
- **Candidate review.** The candidate asked for the assessment submission to align with the JD. The proposed workflow and Kafka scope are pending their decision. No implementation decisions have been accepted or overridden yet.

## Scope agreed

- **Prompt.** Recommend the first release and reconsider whether Kafka earns its place in the sprint.
- **Accepted.** The candidate approved one REST-backed claims workflow, followed by a shared Angular app. The first release covers filing, assignment, requesting and supplying information, and settlement or rejection.
- **Challenged and overridden.** The candidate questioned the Kafka proposal. REST persists each step and lets the claimant retrieve the decision. We dropped Kafka and put the time into workflow and access tests. A notification or reporting consumer would be a reason to revisit the decision.

## Implementation and checks

- **Prompt.** Proceed with the agreed workflow and JD alignment.
- **AI choice.** Use Java 21, Spring Boot, Spring MVC, JPA, Flyway, and a file-backed H2 database. H2 keeps the local setup independent of Docker. The database is a deliberate demo choice and has no SQL Server or Oracle migration coverage.
- **AI choice.** Use four local demo identities. The API checks both role and claim ownership, and the assigned officer is the only one who can record review actions. Claim state and history commit in the same transaction.
- **Check that changed the code.** The summary test found that the projection proxy could not read the status enum. Making the status type accessible fixed it. The concurrency test checks that two officers receive one success and one conflict, and that history shows one assignment.
- **Verification.** Six Spring integration tests passed and Angular produced a production bundle. Chromium completed the claimant/officer settlement flow, confirmed the claim dropped out of exposure, and checked the claimant detail at a 390-pixel viewport. The rejection path passed at the API boundary.
- **Scope still open for production.** Replace demo identities with the company's identity provider, plan data access by market, and validate schema and queries against the target database. The assessment demo uses an approved amount as a decision record and performs no payment.
- **Restart check.** The packaged Spring Boot app restored a saved claim and its history after shutdown and restart against a temporary file-backed H2 database.

## Account and dashboard follow-up

- **Prompt.** The candidate confirmed the original flow worked, then requested login, password reset, claimant registration, and an officer dashboard with date filtering and clickable claims.
- **AI choice.** Keep the officer role on seeded staff accounts. Persist claimant accounts and use the existing Spring Security stack for sessions. A claimant saves a recovery code at registration and gets a replacement when resetting a password. The demo needs no email service.
- **AI choice.** Chart individual estimated losses by incident date and currency. Use a bar per claim so that a selection can open one detail directly. Keep the existing workload and outstanding-exposure summary.
- **Verification.** Eight backend integration tests and the Angular build passed. Chromium repeated the settlement workflow and verified new-account sign-in, recovery, date-range filtering, and chart drill-down. The Windows-local demo restarted on port 4200 and kept the existing claim.

## Email sign-in

- **Prompt.** The candidate preferred email over username for accounts.
- **AI choice.** Use a unique email address for registration, sign-in, and recovery. Keep the internal claim owner stable. Existing claimant accounts can attach an email after signing in and confirming their current password. Password recovery still uses the saved code.
- **Verification.** Nine backend tests passed, including keeping claim access after linking an email to a legacy account. Angular built successfully. Chromium verified registration, sign-in, recovery, and the existing claim flow. The database migration preserved the existing claim in the Windows-local demo.

## Workspace and security review

- **Prompt.** Remove shared demo entry points, improve navigation and role labels, and put officer metrics above the incident queue. Validate the security controls and document first officer setup.
- **AI choice.** Officers get separate Overview, Claims queue, and Claim amounts pages. The overview puts active totals, decisions, and exposure above the recent incidents. The claims list supports search and status filters.
- **AI choice.** Retire shared accounts while preserving claims. A local command provisions officers using a private, expiring activation file. Self-registration remains claimant-only.
- **Review changes.** Preserve historical attribution for staff while omitting staff identifiers from claimant responses. Focus the opened claim on narrow screens and test the takeover of an open claim after its officer is disabled.
- **Security checks.** Keep session and CSRF protection, cap authentication attempts, strengthen local browser headers, and raise the new-password minimum. Advisory scans found issues in the old dependency sets. Angular 22 and Spring Boot 4 removed the findings in the rerun. The H2 version stayed fixed to preserve file compatibility.
- **Verification.** Thirteen API tests passed. Chromium verified officer activation, the signed-in role and menu, overview counts, queue search, chart drill-down, the original claims flow, cookie flags, security headers, plain-text rendering, and mobile layout. Windows reached the updated app, and the previous claim remained in the local database.

## Email-only access

- **Prompt.** Remove the existing-username option and make email the only sign-in and recovery identifier.
- **AI choice.** Remove the fallback and account-linking endpoint. Keep the stable account ID behind the email so claim ownership is unchanged. Accounts without an email become inactive.
- **Verification.** All 13 backend tests passed. Chromium verified email-only registration, sign-in, and password recovery, then completed the original claims workflow. The live Windows-local migration preserved the existing claim.

## Claim evidence

- **Prompt.** Add evidence uploads to the existing information-request workflow.
- **AI choice.** Attach one PDF, PNG, or JPEG to a claimant's response. Keep text-only responses available. Save the file and history change together in the database, and use the existing claim access rules for downloads.
- **Verification.** Fifteen API tests passed. Chromium rejected a disallowed file, uploaded a synthetic estimate, downloaded the same bytes as an officer, and completed settlement. Windows reached the updated app and the previous claim remained in the local database.

## Officer action queue

- **Prompt.** Add a Needs my action view for new claimant replies and unassigned claims.
- **AI choice.** Show replies only to the assigned officer and sort them by the latest reply. Keep opening a claim separate from progressing it. List unassigned claims by submission time and remove them when picked up.
- **Verification.** Sixteen API tests passed. Chromium verified both groups, focus on the latest reply, evidence download, and removal from the action queue after settlement.

## Claims operations and account security

- **Prompt.** Implement the seven remaining application features in sequence.
- **Workflow.** Added claimant notifications for information requests and decisions, team performance by filing date, and optional evidence at first submission. Added staff invitations, roster management, deactivation, and audited reassignment. Added policy checks for coverage and a settlement cap, external payment records, and a Stripe test adapter.
- **Identity.** Added expiring email verification codes and officer authenticator enrollment to Account security. A deployment can require both. Existing local accounts can enroll when ready.
- **Verification.** The final Maven run passed 26 tests and Angular built successfully. Chromium completed the claimant, officer, and administrator workflows, including email delivery to a local SMTP fixture and officer MFA on a new session. The payout adapter passed against a simulated provider. Windows reached the upgraded local app.
