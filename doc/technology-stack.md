# Claims Desk technology stack

Claims Desk is one Angular single-page app backed by one Java Spring Boot service. The browser calls the service over REST. The service enforces access and claim rules and stores application data in an embedded H2 database.

## Components

| Layer | Technology | What it does |
| --- | --- | --- |
| Browser UI | Angular 22, TypeScript 6, HTML, and CSS | Provides claimant and officer workspaces, forms, tables, and clickable claim amount bars. Angular signals manage UI state. |
| Browser build | Angular CLI, Node.js 24, and npm | Runs the local development server and builds the static site. The npm lockfile pins resolved dependencies. |
| Backend | Java 21, Spring Boot 4.2.1, and Spring MVC | Serves JSON REST endpoints and multipart evidence uploads. Bean Validation checks incoming data before services apply claim rules. |
| Authentication and access | Spring Security and `java-otp` | Provides email sign-in, server-side sessions, CSRF protection, and optional officer time-based MFA. The backend checks claim ownership and officer permissions. |
| Persistence | Spring Data JPA with Hibernate, Spring `JdbcClient`, H2 2.3.232, and Flyway | JPA manages claims and their history. `JdbcClient` handles targeted SQL, including team reports and evidence storage. H2 persists data to disk, and Flyway applies versioned schema migrations. |
| Email | Spring Mail over SMTP, with Mailpit for local testing | Delivers password reset PINs and email verification codes. Mailpit captures development mail for inspection in a browser. |
| Payment testing | Spring `RestClient` and Stripe Connect test mode | Exercises a test transfer on settled claims. Staff can also record payments already issued by finance. |
| Backend build and tests | Maven, JUnit 6, and Spring MockMvc | Packages the executable JAR and tests REST workflows using an isolated H2 database. The Stripe tests use a simulated provider. |
| Server deployment | Ubuntu, Nginx, systemd, and Certbot | Nginx serves the Angular build and proxies `/api/` over loopback. systemd runs the backend, and Certbot configures the HTTPS certificate. |

## How a request travels

```mermaid
flowchart LR
    A["Browser running Angular"] -->|REST over the same origin| B["Angular dev proxy or Nginx"]
    B -->|API requests| C["Spring Boot service"]
    C -->|JPA or JDBC| D["Embedded H2 database"]
    C -->|Optional SMTP| E["Mailpit or SMTP provider"]
    C -->|Optional test transfer| F["Stripe Connect test mode"]
```

Locally, Angular serves the app on port `4200` and proxies `/api/` to Spring Boot on port `8080`. On the server, Nginx serves the compiled assets over HTTPS and forwards `/api/` to the backend. Flyway updates the database schema when Spring Boot starts.

A claim decision and its history commit in one transaction. REST returns the updated claim to the browser, and later requests read the persisted state. The current workflow fits one service and database. Kafka becomes useful if separate systems need to process claim events independently.

## Where to look in the repository

| File or directory | Contents |
| --- | --- |
| [frontend/package.json](../frontend/package.json) and [frontend/package-lock.json](../frontend/package-lock.json) | Frontend build scripts and dependency versions |
| [frontend/src/](../frontend/src/) and [frontend/proxy.conf.json](../frontend/proxy.conf.json) | Angular screens, styles, browser state, and local API proxy |
| [backend/pom.xml](../backend/pom.xml) | Java version, Spring Boot starters, Maven configuration, and H2 version |
| [backend/src/main/java/claims/](../backend/src/main/java/claims/) | REST controllers, claims workflow, authentication, reporting, and integrations |
| [backend configuration](../backend/src/main/resources/application.properties) and [Flyway migrations](../backend/src/main/resources/db/migration/) | Application defaults and database schema history |
| [Backend tests](../backend/src/test/java/claims/) | API integration tests and Stripe adapter tests |

See the [README](../README.md) for local setup, the [business rules and flowcharts](business-rules.md) for the interview walkthrough, and the [deployment guide](deployment.md) for the VPS or EC2 setup.
