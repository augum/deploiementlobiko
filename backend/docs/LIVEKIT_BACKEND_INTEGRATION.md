# Backend integration

## Turn it on

The module is **off by default**. While it is off, `/api/calls/**` is refused (401 without a token, 403 `CALLS_DISABLED` with one). Login and account management work either way. Once `CALLS_ENABLED=true`, the application refuses to start if a required value is missing or a secret is under 32 characters.

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `CALLS_ENABLED` | yes | `false` | Turns the module on |
| `JWT_SECRET` | yes with calls, otherwise recommended | random at each start | Signs user tokens. Without it, everyone must log in again after a restart. `openssl rand -hex 32` |
| `LIVEKIT_URL` | yes | | Public URL given to the app, `wss://...` |
| `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` | yes | | Same values as the LiveKit server |
| `LIVEKIT_WEBHOOK_KEY`, `LIVEKIT_WEBHOOK_SECRET` | recommended | API key and secret | Key that signs webhooks |
| `LIVEKIT_API_URL` | no | from `LIVEKIT_URL` | Internal URL used by the backend |
| `LIVEKIT_TOKEN_TTL_SECONDS` | no | `300` | Time allowed to join with a token |
| `JWT_TTL_SECONDS` | no | `604800` | User session length (7 days) |
| `CALL_RING_TIMEOUT_SECONDS` | no | `45` | Ringing time |
| `CALL_CONNECT_TIMEOUT_SECONDS` | no | `60` | Time to connect after accepting |
| `CALL_RECONNECT_GRACE_SECONDS` | no | `30` | Allowed absence during a call |
| `CALL_MAX_DURATION_SECONDS` | no | `7200` | Maximum length of a call |
| `CALL_MAX_INITIATIONS_PER_MINUTE` | no | `5` | Per caller |
| `CALL_PATIENT_TO_PATIENT` | no | `false` | Lets patients call each other |
| `FCM_PROJECT_ID`, `FCM_CREDENTIALS_FILE` | for push | | Without them a phone rings only while the app is open |

LiveKit has no separate "webhook secret": it signs webhooks with one of its API keys. We use a dedicated key pair for this.

## Run it locally

1. Get LiveKit from <https://github.com/livekit/livekit/releases>, then start it with `livekit-server --dev --config-body "webhook: {api_key: devkey, urls: [http://localhost:8087/api/calls/webhooks/livekit]}"` and `LIVEKIT_KEYS="devkey: <32+ characters>"`.
2. Set `CALLS_ENABLED=true`, `JWT_SECRET`, `LIVEKIT_URL=ws://<your LAN IP>:7880`, `LIVEKIT_API_KEY=devkey` and `LIVEKIT_API_SECRET`.
3. Start the application. Swagger lists the endpoints under "Appels" and "Authentification".

## Code map

| Class | Role |
|---|---|
| `CallController`, `AuthController`, `CallWebhookController` | HTTP. The user always comes from the JWT |
| `CallServiceImpl` | User actions and authorization |
| `CallContactController`, `CallContactService` | Which account answers for a doctor, a hospital or a blood bank |
| `CallLifecycleService` | Row lock, ending a call, room deletion, audit |
| `CallWebhookService` | Signature check, idempotency, joins and departures |
| `CallMaintenanceService` | Timeouts, reconciliation with LiveKit, clean-up |
| `LiveKitServiceImpl` | The only class that uses the LiveKit SDK |
| `CallNotificationService`, `FcmPushServiceImpl` | WebSocket events and push |
| `SecurityConfig`, `WebSocketConfig` | JWT, limited to the new routes |
| `CallStatus` | Allowed transitions |

## Database

The project has no Flyway or Liquibase: like every other table, these are created by `spring.jpa.hibernate.ddl-auto=update`. No existing data is changed. For reference, or if you later turn `ddl-auto` off:

```sql
CREATE TABLE call_session (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  call_reference VARCHAR(36) NOT NULL UNIQUE,
  livekit_room_name VARCHAR(64) NOT NULL UNIQUE,
  caller_id BIGINT NOT NULL,
  receiver_id BIGINT NOT NULL,
  contact_type VARCHAR(20),
  contact_id BIGINT,
  call_type VARCHAR(20) NOT NULL,
  call_status VARCHAR(20) NOT NULL,
  end_reason VARCHAR(30),
  initiated_at DATETIME(6) NOT NULL,
  ringing_at DATETIME(6),
  accepted_at DATETIME(6),
  started_at DATETIME(6),
  ended_at DATETIME(6),
  duration_seconds BIGINT,
  caller_sid VARCHAR(64),
  receiver_sid VARCHAR(64),
  caller_left_at DATETIME(6),
  receiver_left_at DATETIME(6),
  room_closed BIT(1) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  KEY idx_call_caller (caller_id, initiated_at),
  KEY idx_call_receiver (receiver_id, initiated_at),
  KEY idx_call_status (call_status),
  KEY idx_call_initiated_at (initiated_at)
);
CREATE TABLE call_device (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  utilisateur_id BIGINT NOT NULL,
  token VARCHAR(512) NOT NULL UNIQUE,
  platform VARCHAR(20) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  KEY idx_call_device_user (utilisateur_id)
);
CREATE TABLE call_webhook_event (
  event_id VARCHAR(100) NOT NULL PRIMARY KEY,
  received_at DATETIME(6) NOT NULL,
  KEY idx_call_webhook_received (received_at)
);
```

Directory records and the accounts that answer for them:

```sql
CREATE TABLE call_contact (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  contact_type VARCHAR(20) NOT NULL,
  contact_id BIGINT NOT NULL,
  utilisateur_id BIGINT NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  UNIQUE KEY uk_call_contact (contact_type, contact_id)
);
-- Only if call_session already exists without these columns:
ALTER TABLE call_session ADD COLUMN contact_type VARCHAR(20) NULL, ADD COLUMN contact_id BIGINT NULL;
```

Rolling back to the previous version needs no SQL: it ignores the extra table and columns.

The table is called `call_session` because `CALL` is a reserved word in MySQL.

## Make a doctor, hospital or blood bank callable

A record is callable once an administrator links it to a user account. In Swagger, log in as an `ADMIN`, choose Authorize, then:

```
PUT /api/calls/contacts/MEDECIN/3      { "utilisateurId": 125 }
```

The link is in its own table because `PUT /api/medecins/{id}` and the similar routes are public: nobody can redirect calls through them.

## Dependencies

- `kotlin.version` and `okhttp.version` are raised in `pom.xml`. Spring Boot 3.0.6 would otherwise force versions older than those the LiveKit SDK needs.
- FCM is called through its HTTP API, without the large `firebase-admin` dependency.

## Tests

`mvn test` needs neither MySQL nor LiveKit: it uses H2, a simulated LiveKit and a local fake FCM server.
