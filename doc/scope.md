# Assessment scope

Claimants and provisioned officers use one Angular app. A claimant files and tracks their own motor or property claims. An officer sees the queue and picks up an unassigned claim. The assigned officer can request more information, settle the claim, or reject it. Only the claimant can respond to an information request. Each change appears in the claim history.

The staff summary counts claims by status and open workload by officer. Outstanding exposure is the sum of claimant-reported estimates for open claims, grouped by currency. It measures stated estimated losses rather than financial reserves. The system also records the approved amount when settling a claim.

The REST API is the acceptance-test boundary. A test should prove the full workflow, ownership and staff assignment, invalid transitions, and the effect of decisions on outstanding exposure.

One Spring Boot service owns the workflow and database transaction. A decision and its history entry commit together. Angular fetches persisted state when a user opens or refreshes a claim. There is no external consumer in this scope, so there is no message broker. A notification consumer would be a candidate for asynchronous delivery.
