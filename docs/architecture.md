# FarmFresh architecture

## Application layout

```text
src/                         React + Vite storefront, dashboards, tracking maps, notifications
backend/src/main/java/       Spring Boot API (auth, orders, dispatch, realtime, push)
backend/src/main/resources/  application config and Flyway migrations (V1–V8)
public/service-worker.js     Background Web Push handler
docs/                        API and architecture notes
```

The browser app is served by Vite in development or Nginx in deployment. The frontend calls the Spring Boot REST API and connects to its SockJS/STOMP endpoint at `/ws`. Spring uses PostgreSQL through JDBC and JPA; Flyway owns schema changes. Google Maps JavaScript API supplies the location picker, consumer tracking map, and admin control-tower map. Configure the browser key as `VITE_GOOGLE_MAPS_API_KEY`, enable Maps JavaScript API and billing in Google Cloud, and restrict the key by referrer and API.

## ERD

```mermaid
erDiagram
    USERS ||--o| FARMERS : "has profile"
    FARMERS ||--o{ FARMS : owns
    FARMS ||--o{ PRODUCTS : lists
    CATEGORIES ||--o{ PRODUCTS : classifies
    USERS ||--o| CARTS : owns
    CARTS ||--o{ CART_ITEMS : contains
    PRODUCTS ||--o{ CART_ITEMS : selected
    USERS ||--o{ ORDERS : places
    ORDERS ||--|{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ ORDER_ITEMS : ordered
    FARMERS ||--o{ ORDER_ITEMS : fulfills
    ORDER_ITEMS ||--o| FARMER_ORDERS : routed
    FARMER_ORDERS ||--o| DELIVERY_JOBS : assigned
    USERS ||--o{ DELIVERY_JOBS : delivers
    ORDERS ||--o{ ORDER_TRACKING : records
    FARMER_ORDERS ||--o{ DISPATCH_OFFERS : offered
    USERS ||--o| DELIVERY_PARTNER_PROFILES : has
    USERS ||--o| RIDER_LOCATIONS : reports
    USERS ||--o{ NOTIFICATIONS : receives
    USERS ||--o{ PUSH_SUBSCRIPTIONS : registers
    USERS ||--o{ REVIEWS : writes
    FARMS ||--o{ REVIEWS : receives
```

The physical schema and indexes are in `backend/src/main/resources/db/migration/`. Users have `ADMIN`, `FARMER`, `CONSUMER`, or `DELIVERY_PARTNER` roles, an auth provider, and an account status. Delivery partners require admin approval. User passwords are BCrypt hashes, not plaintext. Farmer Aadhaar values are encrypted with AES-GCM; configure `FARMCONNECT_PII_ENCRYPTION_KEY` and protect it as a secret. An order item records the farmer and price at order time so later catalog changes do not rewrite order history. Orders persist ASAP or the requested delivery date/time slot plus customer map coordinates. Each ready farmer order can have one delivery job; `dispatch_offers` records sequential, expiring partner offers. `rider_locations` stores the latest partner coordinates, while `order_tracking` and `notifications` persist order events and user alerts. Push subscription endpoints and auth secrets are stored in `push_subscriptions`.

## JWT flow

1. `POST /api/auth/register` accepts a consumer, farmer, or delivery-partner profile. Public callers cannot self-assign `ADMIN`.
2. `POST /api/auth/login` authenticates email/password with BCrypt; `POST /api/auth/google` verifies a GIS credential against Google's JWK set and configured client ID.
3. Consumers become active immediately. Farmers and delivery partners are stored as `PENDING_APPROVAL` and receive no tokens until an admin approves the application.
4. Active users receive a short-lived FarmFresh JWT and a random refresh token. Only a hash of the refresh token is stored; refresh rotates it and logout revokes it.
5. Clients send `Authorization: Bearer <token>`; `JwtAuthenticationFilter` verifies the signature and expiry and populates Spring Security authorities such as `ROLE_CONSUMER`.
6. Spring Security protects the consumer, farmer, and admin route namespaces by role. Admin bootstrap is environment-configured, never public.

Set unique `FARMCONNECT_JWT_SECRET` and `FARMCONNECT_PII_ENCRYPTION_KEY` values of at least 32 bytes in every deployed environment. Rotating either key requires an explicit token/data migration plan. Compose defaults are for local development only.

## Farm discovery and delivery coverage

`DeliveryCoverageService` holds the only coverage rule: a farm delivers to a point when both have coordinates and the great-circle distance is at most `FARMCONNECT_DELIVERY_MAX_DISTANCE_KM` (default 50). Discovery, the basket check, and order placement all use it. Missing coordinates give `UNKNOWN`, which is never treated as deliverable. The rule does not consider rider availability; the 5 km and 10 km limits below apply between rider and farm at dispatch time.

Public farm responses contain village, district, and state, but not street address, coordinates, or contact details.

## Delivery dispatch and realtime flow

1. A farmer advances an item to `READY_FOR_PICKUP`. ASAP orders are dispatched immediately; scheduled orders are dispatched within 30 minutes of their selected window.
2. The dispatcher searches active, online partners with a recent location. It offers the nearest eligible partner within 5 km, up to 10 km, with a 30-second response window. Rejections and timeouts advance to the next partner; the scheduler retries matching every five seconds.
3. Offer acceptance assigns the partner and generates four-digit pickup and delivery OTPs. The OTP hashes and expirations are stored in `delivery_jobs`; only the consumer and farmer receive the relevant delivery codes.
4. The partner advances the validated state machine: `RIDER_ASSIGNED -> ARRIVED_AT_FARM -> PICKED_UP -> OUT_FOR_DELIVERY -> ARRIVED_AT_CUSTOMER -> DELIVERED`. Pickup/delivery transitions require the matching OTP; COD completion also requires explicit cash-collection confirmation.
5. After a successful transaction commit, order changes and rider locations publish to authorized STOMP topics. Notifications are persisted and sent to the user queue; browser push is additionally attempted when VAPID keys are configured.
6. The consumer tracking endpoint returns farm/customer coordinates and rider details. Rider location is withheld until assignment. Location updates are accepted only while the partner is online or has an active trip. Browser GPS permission is required and production must use HTTPS.

The SockJS endpoint `/ws` uses STOMP bearer-token authentication. Subscription authorization checks role and order ownership; only admins can subscribe to control-tower and online-partner topics. Browser clients send GPS to `/app/delivery.location`. The API’s simple broker runs in process and does not provide cross-instance delivery.

The admin dashboard includes pending farmer and delivery-partner queues plus a read-only live control tower. Admins approve delivery-partner applications; dispatch automatically offers each order to the nearest eligible online partner, and assignment is finalized only after that partner accepts. Customer contact and address data are returned only for the assigned partner’s jobs. GPS arrival detection is manual; ETA is a straight-line estimate. The current delivery earning estimate is a fixed local value and should be replaced by a configured pricing policy before production.

## Deployment shape

```text
Browser -> reverse proxy / Nginx (static React + /api proxy)
                              |-> Spring Boot REST + SockJS/STOMP API
                                      |-> PostgreSQL + Flyway
```

For production, put TLS and ingress/rate limiting in a managed reverse proxy, use managed PostgreSQL with backups, inject secrets from a secret manager, and add observability and alerting. Replace the in-process STOMP broker with a shared broker before running multiple API instances. Configure VAPID keys and service-worker hosting for background push. Payment processing, email/SMS delivery, and routed traffic-aware ETA are not included.
