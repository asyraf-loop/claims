# Claims Desk feature flowcharts

Use the [claim lifecycle and interview demo](business-rules.md#claim-lifecycle) to introduce the app, then open the flowchart for the feature the panel asks about.

- [Account access and security](#account-access-and-security)
- [Filing, review, and decisions](#filing-review-and-decisions)
- [Officer reporting](#officer-reporting)
- [Staff administration, policy, and payment](#staff-administration-policy-and-payment)

## Account access and security

### 1. Claimant registration

```mermaid
flowchart TD
    A["Select Create an account"] --> B["Enter email and password"]
    B --> C["Select Create account"] --> D{"Account created?"}
    D -->|Yes| E["Save the recovery code"] --> F["Continue to sign in"]
    D -->|No| G["Review the error and correct the form"] --> B
```

### 2. Sign in and sign out

```mermaid
flowchart TD
    A["Enter email and password"] --> B{"Credentials accepted?"}
    B -->|No| C["Show sign-in error"] --> A
    B -->|Yes| D{"Account security step required?"}
    D -->|Yes| E["Complete email verification or authenticator checks as prompted"] --> F
    D -->|No| F["Open workspace with the user's email, role, and menu"]
    F --> G["Select Sign out"] --> H["End the session and return to sign-in"]
```

### 3. Password reset

```mermaid
flowchart TD
    A["Select Reset password or activate account"] --> B["Enter email, saved recovery code, and new password"]
    B --> C["Select Set password"] --> D{"Reset accepted?"}
    D -->|No| E["Check the email, code, and password"] --> B
    D -->|Yes| F["Old code and prior sessions become invalid"]
    F --> G["Save the replacement code"] --> H["Sign in with the new password"]
```

### 4. Email verification

```mermaid
flowchart TD
    A["Open Account security"] --> B{"Email delivery configured?"}
    B -->|No| C["Page shows delivery is unavailable"]
    B -->|Yes| D["Select Send verification code"] --> E["Enter code from the email and select Verify email"]
    E --> F{"Code valid and unused?"}
    F -->|Yes| G["Email address is marked verified"]
    F -->|No| H["Check the code or request a new one"]
```

### 5. Officer multifactor authentication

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

## Filing, review, and decisions

### 6. File and track a claim

```mermaid
flowchart TD
    A["Claimant opens Report incident"] --> B["Enter claim details and add optional evidence or an owned policy"]
    B --> C["Select Submit claim"] --> D{"Submission accepted?"}
    D -->|No| E["Review the error and correct the submission"] --> B
    D -->|Yes| F["Assign a reference and create an unassigned Submitted claim"]
    F --> G["Claimant tracks status and history from My claims"]
    F --> H["Officer sees the claim in the queue"]
```

### 7. Attach and download evidence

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

### 8. Pick up a claim

```mermaid
flowchart TD
    A["Officer opens Needs my action"] --> B["Select a claim under Unassigned claims"]
    B --> C["Select Assign to me"] --> D{"Assignment succeeds?"}
    D -->|Yes| E["Claim enters In review and leaves the unassigned list"]
    D -->|No| F["Refresh and check the latest assignment"]
```

### 9. Request and provide information

```mermaid
flowchart TD
    A["Assigned officer opens an In review claim"] --> B["Select Request information, write a note, and send"]
    B --> C["Claim moves to Awaiting information and claimant is notified"]
    C --> D["Claimant opens the claim and selects Provide information"]
    D --> E["Send a reply with an optional attachment"]
    E --> F["Claim returns to In review"]
    F --> G["Officer opens the reply from New replies on my claims"]
```

### 10. Settle or reject a claim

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

### 11. Read claim notifications

```mermaid
flowchart TD
    A["Officer requests information or records a decision"] --> B["Create an unread notification for the claim owner"]
    B --> C["Claimant opens Notifications"] --> D["Select the matching notification"]
    D --> E["Open the claim and mark the notification read"]
```

## Officer reporting

### 12. View workload and exposure

```mermaid
flowchart TD
    A["Officer opens Overview"] --> B["Load current claim summary"]
    B --> C["Show status counts and unassigned claims"]
    B --> D["Show open workload by officer"]
    B --> E["Sum estimated loss for open claims by currency"]
    F["Select Refresh after activity in another session"] --> B
```

### 13. Search the claims queue

```mermaid
flowchart TD
    A["Officer opens Claims queue"] --> B["Search by reference, type, or description and optionally filter by status"]
    B --> C{"Matching claims?"}
    C -->|Yes| D["Select a row to open the claim and history"]
    C -->|No| E["Adjust or clear the filters"] --> B
```

### 14. Drill down from the claim amounts chart

```mermaid
flowchart TD
    A["Officer opens Claim amounts"] --> B["Choose currency and incident date range"]
    B --> C["Select Apply filters"] --> D{"Matching claims?"}
    D -->|Yes| E["Show bars for matching estimated losses"] --> F["Select a bar to open that claim"]
    D -->|No| G["Adjust the date range or currency"] --> B
```

### 15. Review team performance

```mermaid
flowchart TD
    A["Officer opens Team performance"] --> B["Set Filed from and Filed through"]
    B --> C["Select Apply dates"] --> D["Select claims by filing date in UTC"]
    D --> E["Show filed count and average elapsed time to first assignment and decision"]
    D --> F["Group currently open claims into age bands"]
```

## Staff administration, policy, and payment

### 16. Invite and activate an officer

```mermaid
flowchart TD
    A["Staff administrator opens Staff administration"] --> B["Enter officer email and optional team, then select Create invitation"]
    B --> C["Share the 24-hour activation code privately"]
    C --> D["Invitee opens Reset password or activate account"]
    D --> E["Enter email and activation code, then set a password"]
    E --> F{"Activation accepted?"}
    F -->|No| G["Check the invitation details with the administrator"]
    F -->|Yes| H["Save the recovery code and sign in as an officer"]
```

### 17. Manage the officer roster

```mermaid
flowchart TD
    A["Staff administrator opens Officer roster"] --> B{"What needs to change?"}
    B -->|Team label| C["Edit Team and select Save team"] --> D["Updated team appears in the roster"]
    B -->|Account access| E["Select Deactivate for an active non-admin officer"]
    E --> F{"Confirm deactivation?"}
    F -->|No| A
    F -->|Yes| G["Officer loses access and open claims can be reassigned"]
```

### 18. Reassign an open claim

```mermaid
flowchart TD
    A["Open the claim in Claims queue"] --> B{"Who takes action?"}
    B -->|Staff administrator| C["Choose an active officer and select Update assignment"]
    B -->|Officer with an inactive previous assignee| D["Select Take over claim"]
    C --> E["Update assignee and record the assignment in history"]
    D --> E
    E --> F["Existing review or awaiting-information stage is preserved"]
```

### 19. Create a policy and check coverage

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

### 20. Record a finance-issued payment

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

### 21. Run a Stripe test transfer

```mermaid
flowchart TD
    A["Staff administrator opens a settled claim"] --> B{"Stripe test integration configured?"}
    B -->|No| C["Test transfer form is unavailable"]
    B -->|Yes| D["Enter a Stripe test connected account"]
    D --> E["Select Run Stripe test transfer"] --> F{"Test transfer confirmed?"}
    F -->|Yes| G["Show the test reference to staff"]
    F -->|No| H["Review the error and check the test transfer before retrying"]
```

See the [business rules guide](business-rules.md#feature-flows) for the button labels and expected results alongside these diagrams.
