# API

Base URL: `https://api2.bdomkikwit.tech`. Swagger shows the same endpoints at `/swagger-ui/index.html`.

Unless marked public, send `Authorization: Bearer <JWT>`. Any `callerId` sent by the client is ignored.

## Authentication

| Endpoint | Body | Result |
|---|---|---|
| `POST /api/auth/register` (public) | `nom`, `prenom`, `login`, `password` (8 to 72 characters), optional `postnom` | 201, always with the `PATIENT` role |
| `POST /api/auth/login` (public) | `login`, `password` | 200. Works for existing accounts |
| `POST /api/auth/refresh` | none | 200, a new JWT. Call it when the app opens |

```json
{ "token": "eyJ...", "expiresAt": "2026-01-08T10:00:00Z", "id": 125, "nom": "Test", "prenom": "Paul", "role": "PATIENT" }
```

## Calls

| Endpoint | Who | Result |
|---|---|---|
| `POST /api/calls/initiate` | anyone logged in | Call access |
| `POST /api/calls/{ref}/accept` | receiver, while ringing | Call access |
| `POST /api/calls/{ref}/reject` | receiver, while ringing | Call details |
| `POST /api/calls/{ref}/cancel` | caller, before the answer | Call details |
| `POST /api/calls/{ref}/end` | either, after the answer | Call details |
| `POST /api/calls/{ref}/token` | participant of an active call | Call access, to rejoin after a crash or network loss |
| `GET /api/calls/availability` | anyone logged in | `available`, plus `code` (`CALLS_DISABLED` or `LIVEKIT_UNAVAILABLE`) and `message` when false. Answers even when calls are off |
| `GET /api/calls/{ref}` | participants | Call details |
| `GET /api/calls/active` | self | List of call details |
| `GET /api/calls/history` | self | Page of call details |
| `GET /api/calls/contacts` | anyone logged in | The directory records that can be called: `[{"contactType":"MEDECIN","contactId":3}]` |
| `GET`, `PUT`, `DELETE /api/calls/contacts/{MEDECIN\|HOPITAL\|BANQUE}/{id}` | `ADMIN` | Reads, sets or removes the account that answers for a record. `PUT` body: `{"utilisateurId":125}`. `DELETE` returns 204 |
| `POST /api/calls/devices` | self | 204. Body: `token`, `platform` (`ANDROID` or `IOS`) |
| `POST /api/calls/devices/remove` | self | 204. Same body. Call it on logout |
| `POST /api/calls/webhooks/livekit` | LiveKit only | Signed webhook |

**Initiate**, request then call access:

```json
{ "contactType": "MEDECIN", "contactId": 3, "callType": "AUDIO" }
```

Send either `contactType` and `contactId` (a directory record), or `receiverId` (a user, as before), never both. A record that has no account answers `RECEIVER_NOT_FOUND` or `RECEIVER_UNAVAILABLE`. No request or response contains a phone number.

```json
{
  "callReference": "0a648b16-a77b-4afc-99b7-bc693e56ed78",
  "callType": "AUDIO",
  "callStatus": "RINGING",
  "roomName": "call-0a648b16-a77b-4afc-99b7-bc693e56ed78",
  "livekitUrl": "wss://livekit.example.com",
  "token": "eyJ...",
  "tokenExpiresAt": "2026-01-01T10:05:00Z",
  "ringExpiresAt": "2026-01-01T10:00:45Z"
}
```

**Call details** never contain a token:

```json
{
  "callReference": "0a648b16-a77b-4afc-99b7-bc693e56ed78",
  "callType": "AUDIO", "callStatus": "COMPLETED", "direction": "OUTGOING",
  "peerId": 125, "peerDisplayName": "Dr Diane Test", "contactType": "MEDECIN", "contactId": 3,
  "initiatedAt": "2026-01-01T10:00:00Z", "acceptedAt": "2026-01-01T10:00:08Z",
  "startedAt": "2026-01-01T10:00:10Z", "endedAt": "2026-01-01T10:03:10Z",
  "durationSeconds": 180, "endReason": "HANGUP"
}
```

`contactType` and `contactId` are null when the call was made with `receiverId`.

**History** parameters, all optional: `callType`, `status`, `direction` (`INCOMING`, `OUTGOING`), `sort` (`DESC` by default, or `ASC`), `page` (from 0), `size` (20 by default, 100 at most). The response has `content`, `page`, `size`, `totalElements` and `totalPages`.

## Errors

```json
{ "timestamp": "...", "status": 409, "error": "Conflict", "code": "RECEIVER_BUSY", "message": "Le correspondant est déjà en appel.", "path": "/api/calls/initiate" }
```

| Status | `code` |
|---|---|
| 400 | `INVALID_REQUEST`, `CANNOT_CALL_SELF` |
| 401 | `UNAUTHENTICATED`, `INVALID_CREDENTIALS`, `INVALID_WEBHOOK_SIGNATURE` |
| 403 | `FORBIDDEN`, `RECEIVER_UNAVAILABLE` (a patient calling a patient) |
| 404 | `RECEIVER_NOT_FOUND`, `CALL_NOT_FOUND` (also returned to non-participants) |
| 409 | `CALLER_BUSY`, `RECEIVER_BUSY`, `CALL_ALREADY_ACCEPTED`, `CALL_ALREADY_REJECTED`, `CALL_ALREADY_TERMINATED`, `CALL_INVALID_STATE`, `LOGIN_ALREADY_USED` |
| 410 | `CALL_EXPIRED` |
| 413 | `PAYLOAD_TOO_LARGE` |
| 429 | `TOO_MANY_REQUESTS` |
| 500 | `TOKEN_GENERATION_FAILED`, `INTERNAL_ERROR` |
| 503 | `LIVEKIT_UNAVAILABLE`, `TEMPORARILY_UNAVAILABLE` |

A network interruption is not an HTTP error: see `PARTICIPANT_LEFT` below.

## Real-time events

STOMP over WebSocket at `wss://<host>/ws/calls` (no SockJS). Send `Authorization: Bearer <JWT>` in the **CONNECT frame**, then subscribe to `/user/queue/calls`. Any other destination, or any message sent by the client, closes the connection.

```json
{
  "event": "INCOMING_CALL", "callReference": "0a648b16-...", "callerId": 98, "callerDisplayName": "Paul Test",
  "callType": "AUDIO", "roomName": "call-0a648b16-...", "ringExpiresAt": "2026-01-01T10:00:45Z", "timestamp": "2026-01-01T10:00:00Z"
}
```

| Event | Sent to | Meaning |
|---|---|---|
| `INCOMING_CALL` | receiver | Show the incoming call |
| `CALL_ACCEPTED` | both | The receiver's other devices stop ringing |
| `CALL_REJECTED`, `CALL_CANCELLED`, `CALL_MISSED`, `CALL_ENDED` | both | Close the call screen. Has `endReason` |
| `PARTICIPANT_JOINED` | the other person | Connected to the media |
| `PARTICIPANT_LEFT` | the other person | Network lost. The call ends after 30 s without a return |

Events other than `INCOMING_CALL` contain only `event`, `callReference`, `callType`, `timestamp` and, at the end, `endReason`. Events missed while offline are not replayed: call `GET /api/calls/active` after each connection.
