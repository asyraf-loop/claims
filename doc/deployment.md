# Deploy Claims Desk to a VPS or EC2

This guide uses one Ubuntu server. Nginx serves the Angular build and terminates HTTPS. It forwards `/api/` to Spring Boot on `127.0.0.1:8080`. A systemd service runs the backend, and the embedded H2 database stays on the server's persistent disk.

This setup is suitable for a portfolio or assessment deployment with synthetic claims. For real claims, apply the shared-deployment requirements in the [security notes](security.md), including verified identities, staff MFA, and access controls for the intended teams.

## 1. Prepare the server and DNS

- Select an Ubuntu LTS VPS or EC2 instance with persistent storage. Point a DNS A record at its stable public IP. The examples use `claims.example.com`. On EC2, a stable IPv4 address can be assigned with an Elastic IP. [AWS Elastic IP documentation](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/elastic-ip-addresses-eip.html)
- Allow inbound TCP 80 and 443 in the provider firewall or EC2 security group. Restrict SSH on TCP 22 to your administration IP or use your provider's managed access. Keep ports 4200 and 8080 closed to public traffic. [AWS security group examples](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/security-group-rules-reference.html)
- Install Java 21, Git, Nginx, and Certbot on the server. Install Maven 3.9 and Node.js 24.15 or later within the 24.x line on the machine that builds the application. The commands below build on the server, which also needs those build tools. [Maven installation](https://maven.apache.org/install.html) · [Node.js downloads](https://nodejs.org/en/download)

On a fresh Ubuntu host with no existing Certbot installation, install the system packages:

```bash
sudo apt update
sudo apt install openjdk-21-jdk-headless git nginx certbot python3-certbot-nginx
```

## 2. Build and stage a release

From a clean checkout of the revision you want to deploy, run:

```bash
mvn -B -f backend/pom.xml clean package
npm --prefix frontend ci
npm --prefix frontend run build
```

Create a dedicated service account once. Its home directory holds the database and private activation files:

```bash
sudo useradd --system --user-group --home-dir /var/lib/claims \
  --shell /usr/sbin/nologin claims
sudo install -d -o claims -g claims -m 0700 /var/lib/claims /var/lib/claims/data
```

Stage the JAR and browser assets in a release directory named for the Git revision. This step also applies to subsequent deployments.

```bash
claims_release="/opt/claims/releases/$(git rev-parse --short=12 HEAD)"
sudo install -d -m 0755 "$claims_release/web"
sudo install -m 0644 backend/target/claims-0.1.0.jar "$claims_release/claims.jar"
sudo cp -R frontend/dist/claims/browser/. "$claims_release/web/"
sudo chmod -R a+rX "$claims_release/web"
```

For the first deployment, point `current` at that release:

```bash
sudo ln -sfnT "$claims_release" /opt/claims/current
```

## 3. Provision the first officer

Run this once before starting the service. Replace `officer@example.com` with the officer's email. When adding an officer later, stop the backend first so the provisioning command has exclusive access to H2.

If you will set the password yourself, run this in an interactive terminal:

```bash
sudo -u claims /usr/bin/java -jar /opt/claims/current/claims.jar \
  --spring.profiles.active=account-admin \
  --spring.datasource.url=jdbc:h2:file:/var/lib/claims/data/claims \
  --officer-email=officer@example.com \
  --prompt-officer-password
```

Enter and confirm a password of at least eight characters at the hidden prompts. Save the recovery code shown and sign in once the service is running. The command creates a new officer or finishes activation for a pending officer. An officer who already has a password uses the normal password reset flow.

To let someone else choose their own password, issue them a private activation code:

```bash
sudo -u claims /usr/bin/java -jar /opt/claims/current/claims.jar \
  --spring.profiles.active=account-admin \
  --spring.datasource.url=jdbc:h2:file:/var/lib/claims/data/claims \
  --officer-email=officer@example.com \
  --activation-file=/var/lib/claims/officer-activation.txt
```

After HTTPS is ready, share your site URL with `/#activate-officer` and give the officer their activation code privately. The officer opens that link and enters their email and code to set a password. The code expires after 24 hours or on first use. Remove the activation file after use and ask the officer to save the replacement recovery code. Public registration creates claimant accounts.

## 4. Run Spring Boot with systemd

Save this unit as `/etc/systemd/system/claims.service`:

```ini
[Unit]
Description=Claims Desk backend
After=network.target

[Service]
User=claims
Group=claims
WorkingDirectory=/var/lib/claims
ExecStart=/usr/bin/java -jar /opt/claims/current/claims.jar
Environment=CLAIMS_SECURE_COOKIES=true
Environment=SERVER_REQUEST_HEADER_FORWARDED_STRATEGY=web-server
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectHome=true
ProtectSystem=strict
ReadWritePaths=/var/lib/claims

[Install]
WantedBy=multi-user.target
```

The working directory makes the app's default relative database path resolve to `/var/lib/claims/data/claims.mv.db`. Secure session cookies are enabled for HTTPS. Spring Boot uses the forwarding headers added by the loopback proxy. [Spring Boot proxy configuration](https://docs.spring.io/spring-boot/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server)

For shared use, configure authenticated SMTP and the MFA encryption key using protected service configuration. Test password reset PIN delivery, email verification, and officer authenticator enrollment before enabling `CLAIMS_REQUIRE_VERIFIED_EMAIL=true` and `CLAIMS_REQUIRE_OFFICER_MFA=true`. Keep the MFA key in the deployment's secret store and include it in the recovery plan so restored accounts can still use their authenticators. [Account verification settings](../README.md#configure-account-verification-and-payments)

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now claims
sudo systemctl status claims --no-pager
curl -fsS -o /dev/null http://127.0.0.1:8080/api/auth/csrf
```

## 5. Serve Angular and enable HTTPS

Save this site as `/etc/nginx/sites-available/claims`. Set `server_name` to your own domain.

```nginx
server {
    listen 80;
    listen [::]:80;
    server_name claims.example.com;

    root /opt/claims/current/web;
    index index.html;

    add_header Content-Security-Policy "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'" always;
    add_header X-Content-Type-Options nosniff always;
    add_header X-Frame-Options DENY always;
    add_header Referrer-Policy no-referrer always;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location = /api {
        return 404;
    }

    location /api/ {
        client_max_body_size 6m;
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Port $server_port;
    }
}
```

This configuration assumes Nginx faces clients directly. It replaces incoming client IP and protocol headers with values from its own connection. If a load balancer or CDN sits in front, configure trusted forwarding for that provider before relying on client-IP throttling. Leave `proxy_pass` without a trailing slash so the backend receives the `/api/` prefix. [Nginx proxy module documentation](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_pass)

The 6 MB request limit leaves room for a 5 MB evidence file and its multipart fields. Files are stored in the H2 database, so the same database backup includes claim evidence.

```bash
sudo ln -s /etc/nginx/sites-available/claims /etc/nginx/sites-enabled/claims
sudo nginx -t
sudo systemctl enable --now nginx
sudo systemctl reload nginx
sudo certbot --nginx --redirect -d claims.example.com
sudo certbot renew --dry-run
```

Check that DNS points to the instance before running Certbot. The HTTP challenge needs public port 80. Certbot configures the certificate and HTTP-to-HTTPS redirect for the named site. [Certbot Nginx instructions](https://eff-certbot.readthedocs.io/en/stable/using.html#nginx) · [Let's Encrypt challenge types](https://letsencrypt.org/docs/challenge-types/#http-01-challenge)

## 6. Verify the deployment

```bash
curl -I http://claims.example.com/
curl -fsSI https://claims.example.com/
curl -fsS -D - -o /dev/null https://claims.example.com/api/auth/csrf
sudo journalctl -u claims -n 60 --no-pager
```

Expect an HTTPS redirect, a successful page response with security headers, and an API response with a `Secure`, `HttpOnly` session cookie. From the browser, activate the officer and complete the [claims walkthrough](../README.md#walk-through-a-claim) with a synthetic claim. Confirm that a claimant can see their own claim and that sign-out clears their access.

| Symptom | Check |
| --- | --- |
| Nginx returns 502 for `/api/` | Check `systemctl status claims`, the backend journal, and the loopback API on port 8080. |
| API requests return Angular HTML | Check the `location /api/` block and confirm that Nginx loaded the intended site. |
| Sign-in works on HTTPS but fails on HTTP | Use the HTTPS URL so the browser can send the secure session cookie. |
| Certbot cannot verify the domain | Check the A record, public port 80, and any AAAA record that points to an unreachable server. |

## 7. Back up, update, and roll back

Use a maintenance window for backups. Stop Claims before copying the database and store a protected copy off the server. The commands below write a root-only archive of the H2 data, without the activation file.

```bash
sudo systemctl stop claims
sudo install -d -m 0700 /var/backups/claims
claims_backup="/var/backups/claims/claims-$(date -u +%Y%m%dT%H%M%SZ).tar.gz"
sudo tar -C /var/lib/claims -czf "$claims_backup" data
sudo chmod 0600 "$claims_backup"
sudo systemctl start claims
```

For updates, build and stage a new release first. Record the current release with `readlink -f /opt/claims/current`. Run the backup steps and leave the service stopped until you switch to the staged release:

```bash
sudo ln -sfnT "$claims_release" /opt/claims/current
sudo systemctl start claims
```

Repeat the HTTPS and browser checks. Flyway runs pending migrations during startup.

For a rollback, stop Claims and switch both the JAR and frontend back by pointing `current` at the recorded release. If the database migrated, restore the matching pre-deployment backup before starting the old release. Keep a separate copy of the post-deployment database before restoring, since a restore excludes claims or accounts created after the backup.

Keep one running Claims backend per H2 database file. Before adding replicas, move to a supported shared database and configure shared sessions and rate limits.
