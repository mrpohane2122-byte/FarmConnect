# FarmConnect

**Connecting Farms Directly to Consumers.**

FarmConnect is a farmer-to-consumer marketplace starter: a responsive React storefront, Spring Boot 3 API, PostgreSQL schema, role-based JWT authentication, farmer approval, Google Identity Services sign-in, and local Docker deployment.

## Run locally

### Storefront

Requires Node.js 20+.

```powershell
npm.cmd install
npm.cmd run dev
```

The marketplace is available at `http://localhost:5173`. Approved farmers can publish harvest listings from their dashboard. Consumers can browse live listings, add them to the basket, and place cash-on-delivery orders after signing in.

### API and database

Requires Java 17+, Maven 3.9+, and PostgreSQL 16+.

```powershell
# Start PostgreSQL and provide its credentials plus the application secrets.
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432/farmconnect"
$env:DATABASE_USERNAME = "farmconnect"
$env:DATABASE_PASSWORD = "your-local-db-password"
$env:FARMCONNECT_JWT_SECRET = "replace-with-a-random-secret-at-least-32-characters"
$env:FARMCONNECT_PII_ENCRYPTION_KEY = "use-a-different-random-secret-of-32-characters"
$env:SMTP_HOST = "smtp.gmail.com"
$env:SMTP_PORT = "587"
$env:SMTP_USERNAME = "supportkunal21@gmail.com"
$env:SMTP_PASSWORD = "your-gmail-app-password"
# Optional: set Google/admin environment variables as described below.
Set-Location backend
mvn spring-boot:run
```

The backend reads `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `FARMCONNECT_JWT_SECRET`, and `FARMCONNECT_PII_ENCRYPTION_KEY` from the process environment. Flyway applies versioned schema migrations on startup. API docs: `http://localhost:8080/swagger-ui.html`.

Email recovery and verification use Gmail SMTP at `smtp.gmail.com:587`, with `supportkunal21@gmail.com` as the sender. Set `SMTP_PASSWORD` to a Gmail App Password (not your regular Google password); enable 2-Step Verification on that Google account before creating an App Password. Verification links expire after 24 hours, while password reset links expire after 30 minutes. Never commit SMTP credentials.

Google sign-in requires a Google OAuth Web client ID configured as `GOOGLE_CLIENT_ID` for the backend and `VITE_GOOGLE_CLIENT_ID` for the Vite app. Add your local app origins (`http://localhost:5173` and, for Docker, `http://localhost:8088`) to the OAuth client’s authorized JavaScript origins. The server verifies Google ID-token signature, issuer, audience, expiry, and verified-email claim before issuing FarmConnect tokens.

Interactive maps and map-based location selection use Google Maps JavaScript API. Enable the Maps JavaScript API and billing in Google Cloud, then set `VITE_GOOGLE_MAPS_API_KEY` in the local `.env` and restart Vite. This browser key is included in frontend assets: restrict it by HTTP referrer to your development/deployment host and by API to Maps JavaScript API. The Google sign-in client ID is not a Maps key. Until configured, location can still be set with browser GPS or the latitude/longitude fields.

To provision the first admin, configure `FARMCONNECT_ADMIN_EMAIL` and `FARMCONNECT_ADMIN_PASSWORD` (at least 16 characters) before starting the API. Admin registration is not public.

### Docker

Requires Docker Compose.

```powershell
Copy-Item .env.example .env
# Edit .env before starting the stack.
docker compose up --build
```

Copy `.env.example` to `.env`, set `DATABASE_PASSWORD` and strong unique values for `FARMCONNECT_JWT_SECRET` and `FARMCONNECT_PII_ENCRYPTION_KEY`, and optionally configure Google/admin values before starting. Open `http://localhost:8088`. Compose defaults are development-only.

## Project map

- `src/` — Vite/React public marketplace, responsive UI, router, Redux Toolkit cart.
- `backend/` — Spring Boot REST API, Spring Security role enforcement, JWT/refresh tokens, Google ID-token verification, farmer approval, JPA and Flyway migrations.
- `docs/architecture.md` — ERD, auth flow, deployment shape, dashboard design.
- `docs/api.md` — implemented endpoints and planned API surface.

## Current scope

Working today: public storefront, live product listings, local basket persistence, consumer/farmer/driver signup, password and Google sign-in, email verification, password reset and change notifications with expiring single-use tokens, short-lived JWTs with rotated/revocable refresh tokens, role-specific route guards, encrypted farmer Aadhaar storage, farmer and driver approval, farmer inventory management, COD ordering with stock checks, scheduled delivery dates and time slots, assigned delivery jobs with pickup/delivery status updates, consumer order history and tracking, farmer incoming orders, authorized admin bootstrap, PostgreSQL migrations, Docker deployment, and OpenAPI UI.

Not yet implemented: login activity audit logs, admin analytics, image uploads, live payments, driver payout/settlement, and production observability. Checkout currently uses cash on delivery and product images use URLs. See [docs/api.md](docs/api.md) before treating this as a production marketplace.

## CI

GitHub Actions runs the frontend production build and backend Maven tests/package on pushes and pull requests.
