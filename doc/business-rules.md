# Claims Desk business rules

## Start here in the interview

A claimant files a motor or property claim and can follow it through to a decision. Any officer can review the queue and pick up an unassigned claim. The assigned officer owns the next decision. The claim history shows who did what and when, and the officer overview shows how much work and estimated loss are still open.

## Claim lifecycle

```mermaid
stateDiagram-v2
    state "In review" as InReview
    state "Awaiting information" as AwaitingInformation
    [*] --> Submitted: Claimant files
    Submitted --> InReview: Officer picks up the claim
    InReview --> AwaitingInformation: Assigned officer requests information
    AwaitingInformation --> InReview: Claimant replies
    InReview --> Settled: Assigned officer approves an amount
    InReview --> Rejected: Assigned officer records a rejection
    Settled --> [*]
    Rejected --> [*]
```

| Rule | What the app does |
| --- | --- |
| Filing | Requires a motor or property claim, an incident date of today or earlier, a description, a supported currency, and a positive estimated loss. The claim starts unassigned. |
| Access | Claimants can view and download evidence for their own claims. Officers can review all claims and download their evidence. Only the assigned officer can request information or record a decision. |
| Information requests | The officer must include a note. The claimant replies with a note while the claim is awaiting information. The reply returns the claim to review, and the cycle can repeat. |
| Evidence | Filing and replies each support one optional PDF, PNG, or JPEG up to 5 MB, with up to 10 files per claim. An invalid attachment prevents the submission or reply from going through. |
| Decisions | Settlement and rejection both require a note. Settlement requires a positive approved amount. A rejection carries no approved amount. Both decisions close the claim. |
| Competing assignments | If two officers pick up the same claim concurrently, only one assignment succeeds. Spring saves the workflow change and its history in the same transaction. |

## What the officer sees

| View | Business rule |
| --- | --- |
| Open workload | Counts submitted, in-review, and awaiting-information claims. The breakdown shows the count per officer and the unassigned count. |
| Outstanding exposure | Adds up the **estimated loss** for open claims by currency. Settlement or rejection removes the full estimate from this figure. This is a workload estimate for the assessment. An insurer's booked reserve would need its own rules and data. |
| Needs my action | Shows unassigned claims and replies on claims assigned to the signed-in officer. Each group lists the oldest items first. A reply stays in the queue until the officer requests more information or makes a decision. |
| Claim amounts | Filters estimates by currency and inclusive **incident date** range. It can include closed claims, and each bar opens its claim. |

## Walk through one claim

1. File a motor claim with an estimated loss of **MYR 1,250**. In **Overview**, show the new unassigned claim and the MYR 1,250 increase in outstanding exposure.
2. Pick it up in **Needs my action** and request a repair estimate. Switch to the claimant, open the request, and reply with a note and a sample PDF.
3. As the officer, open the reply in **Needs my action**, review the evidence, and settle for **MYR 1,100** with a decision note.
4. Show the two amounts in context. **MYR 1,100** is the approved settlement. **MYR 1,250** is the estimate that dropped out of open exposure. Then show the claimant's decision and history.

If the panel asks why REST was enough, explain that each step commits before the API responds. The claim can wait for days in a persisted state while the officer or claimant takes the next action. Kafka would be useful if a separate system needed to consume claim events independently.

## Follow-up features for Q&A

These extensions are in the current app. In the interview, identify which ones you added after the assessment sprint.

| Feature | Rule to explain |
| --- | --- |
| Notifications | Requests for information and decisions create an in-app notification for the claim owner. The notification opens the claim, and the claimant can read the full history there. |
| Team performance | The report groups claims by **filing date** in UTC. It measures elapsed time from filing to first assignment and from filing to decision. Open claims contribute to the aging buckets. |
| Staff administration | A staff administrator can invite officers, disable non-admin officers, and assign or reassign open claims to active officers. An officer can pick up an open claim whose assignee was deactivated. Reassignment preserves the review stage. Team labels organize the roster. |
| Policy coverage | Linking a policy is optional. The claimant can link only their own policy. The incident date, claim type, and currency must match for a positive coverage assessment. The cap is the smaller of the policy limit and the estimated loss after the deductible, floored at zero. For example, MYR 1,250 less a MYR 150 deductible gives a maximum of MYR 1,100 if the policy limit allows it. |
| Payment tracking | A staff administrator can record a finance-issued payment after settlement. The amount must match the approved settlement, and repeating the same payment details creates no duplicate. Stripe can run a test transfer. |
| Account assurance | Claimants self-register by email and officers activate invited accounts. A deployment can require email verification and officer MFA. |

See the [workflow rules](../backend/src/main/java/claims/Claim.java), [service and access checks](../backend/src/main/java/claims/ClaimsService.java), and [integration tests](../backend/src/test/java/claims/ClaimsApiTest.java) for the implementation behind the walkthrough.
