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

## Feature flows

Open the [individual feature flowcharts](feature-flowcharts.md) to show the steps and decision branches visually.

Each row gives the starting point, the clicks to show, and the expected result in the current app. In the interview, identify the features you added after the assessment sprint.

### Account access and security

| Feature | Flow | Expected result |
| --- | --- | --- |
| Claimant registration | From **Sign in**, select **Create an account**. Enter an email and password, select **Create account**, and save the recovery code shown. | **Continue to sign in** takes the claimant back to the sign-in form. |
| Sign in and sign out | Enter the account email and password, then select **Sign in**. Select **Sign out** when finished. | The workspace menu matches the user's role. The header shows the email and role. Signing out ends the session. |
| Password reset | From **Sign in**, select **Reset password or activate account**. Enter the email, saved recovery code, and new password. Select **Set password** and save the replacement code. | The new password works, the old recovery code is invalid, and prior sessions are revoked. |
| Email verification | While signed in, open **Account security** → **Send verification code**. Enter the code from the email and select **Verify email**. | The page shows **Verified for** the account email. This flow requires an SMTP connection. |
| Officer MFA | Open **Account security**, enter the current password, and select **Set up authenticator**. Add the displayed key to a time-based authenticator app and submit its six-digit code with **Enable authenticator**. | On the next sign-in, the officer enters a fresh code and selects **Verify authenticator** to reach the workspace. |

### Filing, review, and decisions

| Feature | Flow | Expected result |
| --- | --- | --- |
| File and track a claim | As a claimant, open **Report incident**, enter the claim details, and select **Submit claim**. Later, open it from **My claims**. | The claim has a reference, starts as **Submitted**, and appears in the officer queue. The claimant can check its status and history. |
| Evidence at filing or reply | Before selecting **Submit claim** or sending a reply, select a file in **Attach evidence (optional)**. To review it, open the claim and select **Download** next to the file name in **Claim history**. | The attachment stays with the submission or reply that added it. |
| Pick up a claim | As an officer, open **Needs my action** → **Unassigned claims**, select the claim, and choose **Assign to me**. | The claim moves to **In review**, shows its assignee, and leaves the unassigned list. |
| Request and provide information | As the assigned officer, select **Request information**, enter a note, and select **Send**. As the claimant, open the claim, select **Provide information**, enter a reply, and select **Send**. | The claim moves to **Awaiting information** and then back to **In review**. The assigned officer can open the reply from **New replies on my claims** and jump to that history entry. |
| Settle or reject | As the assigned officer, select **Record decision**. Choose **Settle** and enter an approved amount, or choose **Reject**. Enter a reason and select **Save decision**. | The claim closes as **Settled** or **Rejected**, its estimated loss leaves open exposure, and the claimant receives a decision notification. |
| Notifications | After an information request or decision, sign in as the claimant and open **Notifications**. Select the matching item. | The claim opens, and the item is marked read. |

### Officer reporting

| Feature | Flow | Expected result |
| --- | --- | --- |
| Overview | Open **Overview** and check the status cards, **Outstanding exposure**, and **Open workload**. Use **Refresh** if the other role just acted. | You can see current claim counts, exposure by currency, and open work by officer. |
| Search the queue | Open **Claims queue** and search by reference, type, or description. Choose a status if needed, then open a row. | The filtered list leads to the selected claim and its history. |
| Chart drill-down | Open **Claim amounts**, choose the incident-date range and currency, select **Apply filters**, and select a bar. | The chart shows matching estimated losses. The bar opens that claim's detail. |
| Team performance | Open **Team performance**, enter **Filed from** and **Filed through**, and select **Apply dates**. | The report groups claims by filing date in UTC and shows average time from filing to first assignment and to decision, plus the current age of open claims. |

### Staff administration, policy, and payment

| Feature | Flow | Expected result |
| --- | --- | --- |
| Invite and activate an officer | As a staff administrator, open **Staff administration**, enter the officer's email and optional team, and select **Create invitation**. Share the activation code privately. The invited officer opens **Reset password or activate account**, enters the email and activation code, and sets a password. | The activation code expires after 24 hours. After activation, the officer saves the new recovery code and can sign in. |
| Manage the roster | In **Staff administration** → **Officer roster**, edit an officer's team and select **Save team**. To remove an active non-admin officer's access, select **Deactivate** and confirm. | The new team label appears in the roster. A deactivated officer loses access, and their open claims can be reassigned. |
| Reassign an open claim | As a staff administrator, open the claim in **Claims queue**, choose an active officer under **Assign to officer**, and select **Update assignment**. An officer can also select **Take over claim** when the previous assignee is inactive. | The assignee changes, the review stage is preserved on an in-progress claim, and the assignment appears in the history. |
| Create and apply a policy | As a staff administrator, open **Policy management**, fill in the claimant's email and policy terms, and select **Save policy**. As that claimant, choose the policy under **Report incident** and submit the claim. | **Policy coverage** displays the assessment and maximum payable. The incident date, type, and currency must match for positive coverage. The cap is the lesser of the policy limit and the estimate after the deductible, floored at zero. |
| Record a finance-issued payment | After finance issues payment, open the settled claim as a staff administrator. Under **Settlement payment**, enter the paid amount, date, and reference, and choose **Record external payment**. | The amount must match the approved settlement. The claimant can see the recorded payment date. Repeating the same payment details creates no duplicate. |
| Run a Stripe test transfer | With Stripe test credentials configured, open a settled claim as a staff administrator. Enter a Stripe test connected account and select **Run Stripe test transfer**. | The staff view shows a test transfer reference. The external payment status is independent of the test transfer. |

For the demo claim, a MYR 1,250 estimate with a MYR 150 deductible gives a MYR 1,100 maximum payable if the policy limit allows it.

See the [workflow rules](../backend/src/main/java/claims/Claim.java), [service and access checks](../backend/src/main/java/claims/ClaimsService.java), and [integration tests](../backend/src/test/java/claims/ClaimsApiTest.java) for the implementation behind the walkthrough.
