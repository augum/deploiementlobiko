# Calling architecture

Two users talk by audio or video inside the Lobiko app. The native dialer is never involved.

```mermaid
flowchart LR
  A[Mobile app - caller] -- "REST + JWT" --> S[Spring Boot]
  B[Mobile app - receiver] -- "REST + JWT" --> S
  S -- "STOMP events /ws/calls" --> A
  S -- "STOMP events /ws/calls" --> B
  S -. "FCM push (app closed)" .-> B
  S -- "create / delete room" --> L[LiveKit]
  L -- "signed webhooks" --> S
  A == "WebRTC audio/video" ==> L
  L == "WebRTC audio/video" ==> B
  S --- D[(MySQL)]
```

- **Spring Boot** decides who may call, answer, join and hang up. It never carries media.
- **LiveKit** carries media. It only accepts tokens signed by Spring Boot.
- **MySQL row locks** guarantee one winner when two actions race (accept against timeout, two callers for one receiver).

## A call, step by step

```mermaid
sequenceDiagram
  participant C as Caller
  participant S as Spring Boot
  participant L as LiveKit
  participant R as Receiver
  C->>S: POST /api/calls/initiate
  S->>L: create room (2 participants max)
  S-->>C: caller token (this room only)
  S-->>R: INCOMING_CALL (no token)
  C->>L: join
  R->>S: POST /api/calls/{ref}/accept
  S-->>R: receiver token
  S-->>C: CALL_ACCEPTED
  R->>L: join
  L->>S: participant_joined webhook, call is IN_PROGRESS
  C->>S: POST /api/calls/{ref}/end
  S->>L: delete room (disconnects both)
  S-->>R: CALL_ENDED
```

## States

```mermaid
stateDiagram-v2
  [*] --> INITIATED
  INITIATED --> RINGING: room created
  INITIATED --> CANCELLED
  INITIATED --> FAILED: LiveKit unavailable
  RINGING --> ACCEPTED
  RINGING --> REJECTED
  RINGING --> CANCELLED
  RINGING --> MISSED: 45 s without answer
  RINGING --> FAILED
  ACCEPTED --> IN_PROGRESS: both connected
  ACCEPTED --> COMPLETED: hang-up
  ACCEPTED --> FAILED: media never connected
  IN_PROGRESS --> COMPLETED
  IN_PROGRESS --> FAILED
```

`durationSeconds` counts from the moment both people are connected to the end, so ringing is excluded. When someone disappears, the call ends at the time they left.

## Automatic endings

| Situation | Result |
|---|---|
| No answer after `CALL_RING_TIMEOUT_SECONDS` | `MISSED` |
| Accepted, but both sides not connected after 60 s | `FAILED` / `CONNECTION_FAILED` |
| A participant is gone for more than 30 s | `COMPLETED` / `PARTICIPANT_LEFT` |
| Longer than 2 h | `COMPLETED` / `MAX_DURATION` |
| A webhook was lost | State corrected by comparing with LiveKit every 20 s |
| Room deletion failed | Retried every 20 s |

## Running several backend instances

Call state, timeouts and the call rate limit are safe with several instances. Two things are local to an instance:

- **WebSocket events** use Spring's in-memory broker, so an event only reaches users connected to the instance that sends it. Before adding a second instance, replace `enableSimpleBroker` with `enableStompBrokerRelay` (RabbitMQ) in `WebSocketConfig`. Until then the app still recovers through push and `GET /api/calls/active`.
- **Login and registration limits** are counted per instance.

One LiveKit node needs no Redis. Redis becomes necessary with several LiveKit nodes.
