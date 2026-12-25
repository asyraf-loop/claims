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

Each feature pairs a flowchart with the steps to demonstrate and the result to expect. In the interview, identify the features you added after the assessment sprint.

- [Account access and security](#account-access-and-security)
- [Filing, review, and decisions](#filing-review-and-decisions)
- [Officer reporting](#officer-reporting)
- [Staff administration, policy, and payment](#staff-administration-policy-and-payment)

### Account access and security

#### 1. Claimant registration

```mermaid
flowchart TD
    A["Select Create an account"] --> B["Enter email and password"]
    B --> C["Select Create account"] --> D{"Account created?"}
    D -->|Yes| E["Save the recovery code"] --> F["Continue to sign in"]
    D -->|No| G["Review the error and correct the form"] --> B
```

**Steps** · From **Sign in**, select **Create an account**. Enter an email and password, select **Create account**, and save the recovery code shown.

**Expected result** · **Continue to sign in** takes the claimant back to the sign-in form.

#### 2. Sign in and sign out

```mermaid
flowchart TD
    A["Enter email and password"] --> B{"Credentials accepted?"}
    B -->|No| C["Show sign-in error"] --> A
    B -->|Yes| D{"Account security step required?"}
    D -->|Yes| E["Complete email verification or authenticator checks as prompted"] --> F
    D -->|No| F["Open workspace with the user's email, role, and menu"]
    F --> G["Select Sign out"] --> H["End the session and return to sign-in"]
```

**Steps** · Enter the account email and password, then select **Sign in**. Select **Sign out** when finished.

**Expected result** · The workspace menu matches the user's role. The header shows the email and role. Signing out ends the session.

#### 3. Password reset

```mermaid
flowchart TD
    A["Select Forgot password? and enter your email"] --> B["Select Send PIN"]
    B --> C["Read the six-digit PIN from your email"]
    C --> D{"PIN verified?"}
    D -->|No| E["Check the PIN or request a new one"] --> C
    D -->|Yes| F["Enter and confirm a new password of at least 8 characters"]
    F --> G["Select Set password"] --> H["Prior sessions end and the user signs in again"]
```

**Steps** · From **Sign in**, select **Forgot password?** and enter the account email. Select **Send PIN**, enter the six-digit PIN from your email, and select **Verify PIN**. Enter and confirm the new password, then select **Set password**.

**Expected result** · The app consumes the PIN, revokes prior sessions, and lets you sign in with your new password. A saved backup code still works through **Use a recovery code** when email is unavailable.

#### 4. Email verification

```mermaid
flowchart TD
    A["Open Account security"] --> B{"Email delivery configured?"}
    B -->|No| C["Page shows delivery is unavailable"]
    B -->|Yes| D["Select Send verification code"] --> E["Enter code from the email and select Verify email"]
    E --> F{"Code valid and unused?"}
    F -->|Yes| G["Email address is marked verified"]
    F -->|No| H["Check the code or request a new one"]
```

**Steps** · While signed in, open **Account security** → **Send verification code**. Enter the code from the email and select **Verify email**.

**Expected result** · The page shows **Verified for** the account email. This flow requires an SMTP connection.

#### 5. Officer MFA

```mermaid
flowchart TD
    A["Officer opens Account security"] --> B{"Authenticator configured on the server?"}
    B -->|No| C["Page shows setup is unavailable"]
    B -->|Yes| D["Enter current password and select Set up authenticator"]
    D --> E["Add setup key to a time-based authenticator app"]
    E --> F["Enter six-digit code and select Enable authenticator"]
    F --> G{"Code accepted?"}
    G -->|No| H["Check the setup key and use a fresh code"] --> F
    G -->|Yes| I["Authenticator is active"] --> J["On next sign-in, enter a fresh code and select Verify authenticator"]
    J --> K["Workspace opens after verification and any required email check"]
```

**Steps** · Open **Account security**, enter the current password, and select **Set up authenticator**. Add the displayed key to a time-based authenticator app and submit its six-digit code with **Enable authenticator**.

**Expected result** · On the next sign-in, the officer enters a fresh code and selects **Verify authenticator** to reach the workspace.

### Filing, review, and decisions

#### 6. File and track a claim

```mermaid
flowchart TD
    A["Claimant opens Report incident"] --> B["Enter claim details and add optional evidence or an owned policy"]
    B --> C["Select Submit claim"] --> D{"Submission accepted?"}
    D -->|No| E["Review the error and correct the submission"] --> B
    D -->|Yes| F["Assign a reference and create an unassigned Submitted claim"]
    F --> G["Claimant tracks status and history from My claims"]
    F --> H["Officer sees the claim in the queue"]
```

**Steps** · As a claimant, open **Report incident**, enter the claim details, and select **Submit claim**. Later, open it from **My claims**.

**Expected result** · The claim has a reference, starts as **Submitted**, and appears in the officer queue. The claimant can check its status and history.

#### 7. Evidence at filing or reply

```mermaid
flowchart TD
    A["File a claim or reply to an information request"] --> B{"Evidence selected?"}
    B -->|No| C["Submit without a file"]
    B -->|Yes| D["Choose a PDF, PNG, or JPEG up to 5 MB"]
    D --> E{"Attachment passes validation?"}
    E -->|No| F["Correct or remove the file before proceeding"] --> B
    E -->|Yes| G["Save the attachment with the submission or reply"]
    G --> H["Claim owner or officer opens Claim history and downloads the file"]
```

**Steps** · Before selecting **Submit claim** or sending a reply, select a file in **Attach evidence (optional)**. To review it, open the claim and select **Download** next to the file name in **Claim history**.

**Expected result** · The attachment stays with the submission or reply that added it.

#### 8. Pick up a claim

```mermaid
flowchart TD
    A["Officer opens Needs my action"] --> B["Select a claim under Unassigned claims"]
    B --> C["Select Assign to me"] --> D{"Assignment succeeds?"}
    D -->|Yes| E["Claim enters In review and leaves the unassigned list"]
    D -->|No| F["Refresh and check the latest assignment"]
```

**Steps** · As an officer, open **Needs my action** → **Unassigned claims**, select the claim, and choose **Assign to me**.

**Expected result** · The claim moves to **In review**, shows its assignee, and leaves the unassigned list.

#### 9. Request and provide information

```mermaid
flowchart TD
    A["Assigned officer opens an In review claim"] --> B["Select Request information, write a note, and send"]
    B --> C["Claim moves to Awaiting information and claimant is notified"]
    C --> D["Claimant opens the claim and selects Provide information"]
    D --> E["Send a reply with an optional attachment"]
    E --> F["Claim returns to In review"]
    F --> G["Officer opens the reply from New replies on my claims"]
```

**Steps** · As the assigned officer, select **Request information**, enter a note, and select **Send**. As the claimant, open the claim, select **Provide information**, enter a reply, and select **Send**.

**Expected result** · The claim moves to **Awaiting information** and then back to **In review**. The assigned officer can open the reply from **New replies on my claims** and jump to that history entry.

#### 10. Settle or reject

```mermaid
flowchart TD
    A["Assigned officer selects Record decision on an In review claim"] --> B{"Decision?"}
    B -->|Settle| C["Enter a positive approved amount within any policy cap"]
    B -->|Reject| D["Choose Reject"]
    C --> E["Enter the reason and select Save decision"]
    D --> E
    E --> F{"Decision accepted?"}
    F -->|No| G["Review the error before retrying"]
    F -->|Yes| H["Close as Settled or Rejected and write to history"]
    H --> I["Remove estimated loss from open exposure and notify claimant"]
```

**Steps** · As the assigned officer, select **Record decision**. Choose **Settle** and enter an approved amount, or choose **Reject**. Enter a reason and select **Save decision**.

**Expected result** · The claim closes as **Settled** or **Rejected**, its estimated loss leaves open exposure, and the claimant receives a decision notification.

#### 11. Notifications

```mermaid
flowchart TD
    A["Officer requests information or records a decision"] --> B["Create an unread notification for the claim owner"]
    B --> C["Claimant opens Notifications"] --> D["Select the matching notification"]
    D --> E["Open the claim and mark the notification read"]
```

**Steps** · After an information request or decision, sign in as the claimant and open **Notifications**. Select the matching item.

**Expected result** · The claim opens, and the item is marked read.

### Officer reporting

#### 12. Overview

```mermaid
flowchart TD
    A["Officer opens Overview"] --> B["Load current claim summary"]
    B --> C["Show status counts and unassigned claims"]
    B --> D["Show open workload by officer"]
    B --> E["Sum estimated loss for open claims by currency"]
    F["Select Refresh after activity in another session"] --> B
```

**Steps** · Open **Overview** and check the status cards, **Outstanding exposure**, and **Open workload**. Use **Refresh** if the other role just acted.

**Expected result** · You can see current claim counts, exposure by currency, and open work by officer.

#### 13. Search the queue

```mermaid
flowchart TD
    A["Officer opens Claims queue"] --> B["Search by reference, type, or description and optionally filter by status"]
    B --> C{"Matching claims?"}
    C -->|Yes| D["Select a row to open the claim and history"]
    C -->|No| E["Adjust or clear the filters"] --> B
```

**Steps** · Open **Claims queue** and search by reference, type, or description. Choose a status if needed, then open a row.

**Expected result** · The filtered list leads to the selected claim and its history.

#### 14. Chart drill-down

```mermaid
flowchart TD
    A["Officer opens Claim amounts"] --> B["Choose currency and incident date range"]
    B --> C["Select Apply filters"] --> D{"Matching claims?"}
    D -->|Yes| E["Show bars for matching estimated losses"] --> F["Select a bar to open that claim"]
    D -->|No| G["Adjust the date range or currency"] --> B
```

**Steps** · Open **Claim amounts**, choose the incident-date range and currency, select **Apply filters**, and select a bar.

**Expected result** · The chart shows matching estimated losses. The bar opens that claim's detail.

#### 15. Team performance

```mermaid
flowchart TD
    A["Officer opens Team performance"] --> B["Set Filed from and Filed through"]
    B --> C["Select Apply dates"] --> D["Select claims by filing date in UTC"]
    D --> E["Show filed count and average elapsed time to first assignment and decision"]
    D --> F["Group currently open claims into age bands"]
```

**Steps** · Open **Team performance**, enter **Filed from** and **Filed through**, and select **Apply dates**.

**Expected result** · The report groups claims by filing date in UTC and shows average time from filing to first assignment and to decision, plus the current age of open claims.

### Staff administration, policy, and payment

#### 16. Invite and activate an officer

```mermaid
flowchart TD
    A["Staff administrator opens Staff administration"] --> B["Enter officer email and optional team, then select Create invitation"]
    B --> C["Share the 24-hour activation code privately"]
    C --> D["Invitee selects Activate officer account"]
    D --> E["Enter email and activation code, then set a password"]
    E --> F{"Activation accepted?"}
    F -->|No| G["Check the invitation details with the administrator"]
    F -->|Yes| H["Save the recovery code and sign in as an officer"]
```

**Steps** · As a staff administrator, open **Staff administration**, enter the officer's email and optional team, and select **Create invitation**. Share the activation code privately. The invited officer opens **Activate officer account**, enters the email and activation code, and sets a password.

**Expected result** · The activation code expires after 24 hours. After activation, the officer saves the new recovery code and can sign in.

#### 17. Manage the roster

```mermaid
flowchart TD
    A["Staff administrator opens Officer roster"] --> B{"What needs to change?"}
    B -->|Team label| C["Edit Team and select Save team"] --> D["Updated team appears in the roster"]
    B -->|Account access| E["Select Deactivate for an active non-admin officer"]
    E --> F{"Confirm deactivation?"}
    F -->|No| A
    F -->|Yes| G["Officer loses access and open claims can be reassigned"]
```

**Steps** · In **Staff administration** → **Officer roster**, edit an officer's team and select **Save team**. To remove an active non-admin officer's access, select **Deactivate** and confirm.

**Expected result** · The new team label appears in the roster. A deactivated officer loses access, and their open claims can be reassigned.

#### 18. Reassign an open claim

```mermaid
flowchart TD
    A["Open the claim in Claims queue"] --> B{"Who takes action?"}
    B -->|Staff administrator| C["Choose an active officer and select Update assignment"]
    B -->|Officer with an inactive previous assignee| D["Select Take over claim"]
    C --> E["Update assignee and record the assignment in history"]
    D --> E
    E --> F["Existing review or awaiting-information stage is preserved"]
```

**Steps** · As a staff administrator, open the claim in **Claims queue**, choose an active officer under **Assign to officer**, and select **Update assignment**. An officer can also select **Take over claim** when the previous assignee is inactive.

**Expected result** · The assignee changes, the review stage is preserved on an in-progress claim, and the assignment appears in the history.

#### 19. Create and apply a policy

```mermaid
flowchart TD
    A["Staff administrator opens Policy management"] --> B["Enter the claimant email and policy terms, then select Save policy"]
    B --> C["Claimant selects the owned policy when filing"]
    C --> D{"Incident date, claim type, and currency match?"}
    D -->|No| E["Show the coverage finding and a zero maximum payable"]
    D -->|Yes| F["Subtract deductible from estimate, floor at zero, and apply policy limit"]
    F --> G["Show the assessment and maximum payable"]
    E --> H["Apply the calculated cap when the officer enters a settlement"]
    G --> H
```

**Steps** · As a staff administrator, open **Policy management**, fill in the claimant's email and policy terms, and select **Save policy**. As that claimant, choose the policy under **Report incident** and submit the claim.

**Expected result** · **Policy coverage** displays the assessment and maximum payable. The incident date, type, and currency must match for positive coverage. The cap is the lesser of the policy limit and the estimate after the deductible, floored at zero.

#### 20. Record a finance-issued payment

```mermaid
flowchart TD
    A["Finance has issued payment for a settled claim"] --> B["Staff administrator opens Settlement payment"]
    B --> C["Enter amount, date, and reference, then select Record external payment"]
    C --> D{"Amount matches the approved settlement?"}
    D -->|No| E["Check the payment against the settlement"] --> C
    D -->|Yes| F{"Payment record accepted?"}
    F -->|Yes| G["Show the recorded payment date to the claimant"]
    F -->|No| H["Check for conflicting payment details or reference"]
```

**Steps** · After finance issues payment, open the settled claim as a staff administrator. Under **Settlement payment**, enter the paid amount, date, and reference, and choose **Record external payment**.

**Expected result** · The amount must match the approved settlement. The claimant can see the recorded payment date. Repeating the same payment details creates no duplicate.

#### 21. Run a Stripe test transfer

```mermaid
flowchart TD
    A["Staff administrator opens a settled claim"] --> B{"Stripe test integration configured?"}
    B -->|No| C["Test transfer form is unavailable"]
    B -->|Yes| D["Enter a Stripe test connected account"]
    D --> E["Select Run Stripe test transfer"] --> F{"Test transfer confirmed?"}
    F -->|Yes| G["Show the test reference to staff"]
    F -->|No| H["Review the error and check the test transfer before retrying"]
```

**Steps** · With Stripe test credentials configured, open a settled claim as a staff administrator. Enter a Stripe test connected account and select **Run Stripe test transfer**.

**Expected result** · The staff view shows a test transfer reference. The external payment status is independent of the test transfer.

For the demo claim, a MYR 1,250 estimate with a MYR 150 deductible gives a MYR 1,100 maximum payable if the policy limit allows it.

See the [workflow rules](../backend/src/main/java/claims/Claim.java), [service and access checks](../backend/src/main/java/claims/ClaimsService.java), and [integration tests](../backend/src/test/java/claims/ClaimsApiTest.java) for the implementation behind the walkthrough.
