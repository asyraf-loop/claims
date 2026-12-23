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
