# Authentication and API notes

Base URL: `/api`. Interactive API docs are served at `/swagger-ui.html`.

## Authentication

| Method | Path | Access | Behavior |
|---|---|---|---|
| POST | `/auth/register` | Public | Create a `CONSUMER`, `FARMER`, or `DELIVERY_PARTNER` local account |
| POST | `/auth/login` | Public | Authenticate with email/password |
| POST | `/auth/google` | Public | Verify Google Identity Services ID token and create/login account |
| POST | `/auth/refresh` | Public, refresh token required | Rotate the one-time refresh token and issue a new access JWT |
| POST | `/auth/logout` | Public, refresh token required | Revoke refresh token |
| POST | `/auth/forgot-password` | Public | Send a generic, role-independent password reset email |
| POST | `/auth/reset-password` | Public, one-time token required | Change password, revoke refresh tokens, and send a confirmation email |
| POST | `/auth/email-verification/request` | Public | Send a verification link without disclosing whether an account needs verification |
| POST | `/auth/email-verification/verify` | Public, one-time token required | Verify email for any role; approval remains a separate farmer/driver requirement |

Consumer registration payload:

```json
{
  "name": "Asha Rao",
  "email": "asha@example.com",
  "phone": "+919876543210",
  "password": "a-long-password",
  "role": "CONSUMER",
  "consumer": {
    "address": "12 Farm Road",
    "city": "Pune",
    "pincode": "411001"
  }
}
```

Farmer registration uses the same top-level identity fields with `"role": "FARMER"` and a `farmer` object containing `farmName`, `farmAddress`, `village`, `district`, `state`, `pincode`, `farmSize`, `primaryCrops`, `aadhaarNumber`, and optional `farmLicense`. Farmer accounts require email verification and start `PENDING_APPROVAL`; they receive no access or refresh token until both verification and admin approval are complete. Aadhaar is stored as AES-GCM ciphertext; the admin queue only receives its last four digits.

Driver registration uses the top-level identity fields with `"role": "DRIVER"` (the existing internal role is `DELIVERY_PARTNER`). A full name and phone number are required. Driver accounts require email verification and start `PENDING_APPROVAL`; they receive no tokens until both verification and admin approval are complete.

Authentication responses include `token`, `refreshToken`, `role`, `status`, `name`, and `emailVerified`. Consumer accounts require email verification before receiving tokens. Admin accounts are provisioned only through the authorized bootstrap process, and require email verification too. Access tokens expire after 15 minutes by default. Refresh tokens are opaque, stored only as SHA-256 hashes, rotated on refresh, and revocable on logout. The SPA keeps tokens in local storage for this starter; a production deployment should prefer Secure, HttpOnly cookies and add CSRF protection.

Google registration uses a GIS `credential` (ID token), plus the selected `role` and required role-specific profile data. The backend verifies signature using Google's JWK set and checks token expiry, issuer, audience (`GOOGLE_CLIENT_ID`), and `email_verified`. Existing Google accounts can sign in with only the credential. Set the same Google Web client ID as `GOOGLE_CLIENT_ID` on the API and `VITE_GOOGLE_CLIENT_ID` on the frontend.

## Role-protected endpoints

| Method | Path | Access | Behavior |
|---|---|---|---|
| GET | `/products?q=` | Public | Search active, in-stock farm products |
| GET | `/farms/discover?latitude=&longitude=&q=&category=&page=&size=` | Public | Page of farms. With coordinates, only farms that can deliver there, nearest first; without, every active farm with delivery `UNKNOWN`. `q` matches farm name, in-stock produce name, or category |
| GET | `/farms/categories?latitude=&longitude=` | Public | Categories in stock at those farms, with farm counts |
| GET | `/farms/{farmId}?latitude=&longitude=` | Public | Farm summary with `deliveryStatus`: `DELIVERABLE`, `OUT_OF_RANGE`, or `UNKNOWN`. 404 when the farm is missing or inactive |
| GET | `/farms/{farmId}/products?q=&category=&page=&size=` | Public | Page of one farm’s catalog, sold-out items last |
| GET | `/farms/delivery-check?farmIds=&latitude=&longitude=` | Public | Delivery status of up to 50 farms, used to recheck a basket. Inactive farms are `UNAVAILABLE` |
| GET | `/farmer/products` | `ROLE_FARMER` | List the signed-in farmer’s harvest listings |
| POST | `/farmer/products` | Approved `ROLE_FARMER` | Publish a product listing; creates the farmer’s first farm record when needed |
| PUT | `/farmer/products/{id}` | Owner `ROLE_FARMER` | Update a listing and its available stock |
| DELETE | `/farmer/products/{id}` | Owner `ROLE_FARMER` | Deactivate a listing |
| POST | `/orders` | `ROLE_CONSUMER` | Place a COD order; validates and decrements stock transactionally. Delivery coordinates are required (400), and 409 names any item whose farm cannot deliver to them |
| GET | `/orders` | `ROLE_CONSUMER` | List the signed-in consumer’s orders from the last 30 days |
| GET | `/orders/{id}` | `ROLE_CONSUMER` | View owned order details, item fulfillment, tracking events, and shipment information |
| GET | `/orders/{id}/tracking` | `ROLE_CONSUMER` | Get farm/customer map points, item delivery states, assigned rider details, and latest rider location |
| GET | `/farmer/orders` | Approved `ROLE_FARMER` | List incoming order items, customer contact, delivery, and payment details |
| PATCH | `/farmer/orders/{id}` | Approved `ROLE_FARMER` | Accept/reject an order item or advance it through fulfillment |
| PATCH | `/farmer/orders/{id}/payment-received` | Approved `ROLE_FARMER` | Record COD received after delivery |
| GET | `/delivery/jobs/available` | Active `ROLE_DELIVERY_PARTNER` | View ready farm pickups without customer contact/address details |
| GET | `/delivery/jobs/mine` | Active `ROLE_DELIVERY_PARTNER` | View assigned deliveries and their delivery details |
| GET | `/delivery/profile` | Active `ROLE_DELIVERY_PARTNER` | Read partner vehicle and availability profile |
| PUT | `/delivery/profile` | Active `ROLE_DELIVERY_PARTNER` | Update vehicle type and registration |
| PUT | `/delivery/availability` | Active `ROLE_DELIVERY_PARTNER` | Set online/offline availability |
| GET | `/delivery/offers` | Active `ROLE_DELIVERY_PARTNER` | List current pickup offers |
| PATCH | `/delivery/offers/{offerId}/accept` | Active `ROLE_DELIVERY_PARTNER` | Accept an unexpired offer assigned to this partner |
| PATCH | `/delivery/offers/{offerId}/reject` | Active `ROLE_DELIVERY_PARTNER` | Reject an offer and advance matching to the next partner |
| PATCH | `/delivery/jobs/{farmerOrderId}/status` | Assigned `ROLE_DELIVERY_PARTNER` | Advance delivery state; verify pickup/delivery OTP and COD collection |
| GET | `/delivery/earnings` | Active `ROLE_DELIVERY_PARTNER` | View completed-delivery earnings and COD collected |
| GET | `/notifications` | Authenticated | List the signed-in user’s in-app notifications |
| PATCH | `/notifications/{id}/read` | Authenticated | Mark an owned notification as read |
| PATCH | `/notifications/read-all` | Authenticated | Mark all notifications as read |
| GET | `/notifications/push/vapid-key` | Authenticated | Get the public VAPID key, or service-unavailable if push is not configured |
| PUT | `/notifications/push-subscriptions` | Authenticated | Register a browser push subscription |
| DELETE | `/notifications/push-subscriptions` | Authenticated | Remove a browser push subscription |
| GET | `/farmer/orders/analytics` | Approved `ROLE_FARMER` | Revenue, payment, inventory, sales-trend, and top-product summaries |
| GET | `/farmer/profile` | Approved `ROLE_FARMER` | View account and farm settings |
| PUT | `/farmer/profile` | Approved `ROLE_FARMER` | Update name, phone, and farm details |
| GET | `/farmer/reviews` | Approved `ROLE_FARMER` | View customer reviews for the farmer’s farms |
| GET | `/reviews/farm/{farmId}` | Public | List public reviews for a farm |
| POST | `/reviews` | `ROLE_CONSUMER` | Submit or update a review after a delivered order from that farm |
| GET | `/admin/orders` | `ROLE_ADMIN` | Monitor order, item fulfillment, payment, and shipment details |
| GET | `/admin/farmers/pending` | `ROLE_ADMIN` | List pending farmer applications; Aadhaar is masked |
| PATCH | `/admin/farmers/{id}/approve` | `ROLE_ADMIN` | Approve a pending farmer and activate login |
| PATCH | `/admin/farmers/{id}/suspend` | `ROLE_ADMIN` | Suspend farmer account |
| GET | `/admin/delivery-partners/pending` | `ROLE_ADMIN` | List delivery partner applications |
| PATCH | `/admin/delivery-partners/{id}/approve` | `ROLE_ADMIN` | Approve and activate a delivery partner |
| GET | `/admin/control-tower` | `ROLE_ADMIN` | Snapshot of active jobs and online partner locations |

Order placement payload:

```json
{
  "deliveryAddress": "12 Farm Road, Pune, 411001",
  "deliveryLatitude": 18.5204,
  "deliveryLongitude": 73.8567,
  "scheduledDeliveryDate": "2026-12-12",
  "deliveryTimeSlot": "MORNING",
  "items": [
    { "productId": "product-uuid", "quantity": 2 }
  ]
}
```

The checkout uses cash on delivery. Include both map coordinates for dispatch and tracking; the farmer’s farm coordinates must also be set in the farmer profile. The Google Maps picker uses `VITE_GOOGLE_MAPS_API_KEY`; enable Maps JavaScript API and billing, then restrict the browser key to your site referrers and Maps JavaScript API. Delivery can be requested as soon as possible (omit both scheduling fields), or scheduled within the next 30 days using `scheduledDeliveryDate` and a time slot: `MORNING` (08:00–11:00), `MIDDAY` (11:00–14:00), `AFTERNOON` (14:00–17:00), or `EVENING` (17:00–20:00). Scheduled dispatch starts within 30 minutes of the selected slot. The cart is kept in the browser until checkout; stock is checked and decremented by the API when an order is placed.

Farmer order status transitions are `PENDING -> ACCEPTED -> PREPARING -> READY_FOR_PICKUP`. Marking an item ready starts dispatch when its scheduled window is open. Eligible online partners with a location update in the last two minutes are offered the pickup one at a time: the nearest partner within 5 km is preferred, with a 10 km maximum radius; each offer expires after 30 seconds. The order is assigned only when the partner accepts; rejection or expiry advances the search. Admins approve delivery-partner applications but do not assign orders. If no eligible partner is available, the order remains in `SEARCHING_RIDER` and matching is retried.

The delivery-job lifecycle is `SEARCHING_RIDER -> RIDER_ASSIGNED -> ARRIVED_AT_FARM -> PICKED_UP -> OUT_FOR_DELIVERY -> ARRIVED_AT_CUSTOMER -> DELIVERED`. Each transition is validated by the API. At pickup and delivery, the assigned partner submits the corresponding four-digit OTP; OTPs are stored as hashes, expire after 24 hours, and are limited to five failed attempts. Completing a COD delivery also requires `codCollected: true`. Admin assignment is limited to online, active partners who are not already on a delivery, and to searches that have lasted at least two minutes.

The partner dashboard sends browser GPS only while online or on an active trip. Partners must grant location permission; browser geolocation requires HTTPS in deployment (localhost is allowed for development). Dispatch only offers jobs to online partners with a GPS update from the last two minutes. Consumer tracking exposes the latest location only after rider assignment; admin control-tower access requires the admin role. Only the assigned partner receives the customer address and contact information. Arrival is currently partner-reported; automatic geofence arrival is not implemented. ETA is an approximate straight-line estimate, not a routed traffic ETA.

The legacy `/delivery/jobs/{farmerOrderId}/claim` route is not the dispatch path; offers must be accepted through `/delivery/offers/{offerId}/accept`. Legacy status updates that bypass the OTP/state machine are rejected. A delivered COD item can still be marked paid by the farmer; this records payment received but does not transfer or release funds through a payment provider. Consumers may review a farm after at least one of their orders from that farm is delivered; each consumer can edit their review for that farm.

## Realtime transport

The SockJS endpoint is `/ws`; clients connect using STOMP and pass `Authorization: Bearer <access-token>` in the STOMP `CONNECT` headers. The server uses an in-process simple broker.

| Destination | Purpose | Subscription access |
|---|---|---|
| `/user/queue/notifications` | User-specific notification events | Authenticated user |
| `/user/queue/delivery-offers` | Pickup offers | Authenticated user |
| `/user/queue/availability` | Partner availability updates | Authenticated user |
| `/topic/order.{orderId}` | Order and delivery lifecycle events | Order consumer, involved farmer, assigned partner, or admin |
| `/topic/order.{orderId}.location` | Assigned rider location and ETA | Same order participants and admin |
| `/topic/admin/control-tower` | Control-tower order, partner, and location events | Admin only |
| `/app/delivery.location` | Partner GPS updates (`latitude`, `longitude`, optional `heading`, `speedMps`) | Delivery partner only |

The API persists in-app notifications and attempts Web Push when valid VAPID keys are configured. Set `FARMCONNECT_PUSH_PUBLIC_KEY`, `FARMCONNECT_PUSH_PRIVATE_KEY`, and optionally `FARMCONNECT_PUSH_SUBJECT`; the frontend subscription flow requires browser notification permission. Push is unavailable when these keys are absent.

Consumer order and cart routes require `ROLE_CONSUMER`; review submissions require `ROLE_CONSUMER`, while farm review listings are public. `/farmer/**` requires `ROLE_FARMER`, `/delivery/**` requires `ROLE_DELIVERY_PARTNER`, and `/admin/**` requires `ROLE_ADMIN`.

Provision the first admin with `FARMCONNECT_ADMIN_EMAIL` and `FARMCONNECT_ADMIN_PASSWORD` (minimum 16 characters) at API startup. Public registration rejects the `ADMIN` role.

Password reset tokens and email-verification tokens are single-use, stored only as SHA-256 hashes, and rate-limited per account. Resetting a password revokes refresh tokens but does not change role, approval, delivery availability, assignment, or history. All recovery and verification messages use Gmail SMTP (`smtp.gmail.com:587`) from `supportkunal21@gmail.com`; set `SMTP_PASSWORD` to that account's Gmail App Password, plus `SMTP_USERNAME`, `FARMCONNECT_PASSWORD_RESET_URL`, `FARMCONNECT_EMAIL_VERIFICATION_URL`, and `FARMCONNECT_PASSWORD_RESET_FROM`. The API never returns either token. Login activity audit logs, admin revenue analytics, image uploads, and live payment integration require additional services or endpoints. Product images currently use optional URLs. The simple WebSocket broker is intended for a single API instance; production horizontal scaling needs a shared broker. See [architecture.md](architecture.md) for the ERD and deployment notes.
