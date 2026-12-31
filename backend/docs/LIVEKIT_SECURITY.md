# Security

## Fix before real patients use this

Account management is closed: `/api/utilisateurs`, and creating or changing roles, require a JWT whose user has the `ADMIN` role. The role is read from the database on each request. Passwords are no longer returned. While the module is off, these routes answer 403.

Still open:

| Existing behaviour | Consequence |
|---|---|
| Doctors, hospitals, blood banks, specialties and photos can be changed without logging in | Anyone can alter this data. The mobile app and the web app must be checked before closing it |

Also, `application.properties` contains a database password, and a commented one for a hosted PostgreSQL. Both are in Git history: change them.

## Protections in place

| Risk | Protection |
|---|---|
| Acting as someone else | Identity comes only from the signed JWT (HS256, issuer and expiry checked) |
| Reading or controlling another person's call | Participants only. Others get 404, so a call's existence is not revealed |
| Joining by guessing a room name | A token signed by the backend is required, and names are random UUIDs |
| Receiver listening before answering | Their token is only created on acceptance |
| Turning an audio call into video | Tokens list the allowed sources: microphone, plus camera for video |
| Reusing a token after the call | Tokens allow 5 minutes to join, and deleted rooms cannot be recreated (`auto_create: false`) |
| A third participant | Rooms are limited to 2 |
| Forged or replayed webhooks | Signature and body hash checked, each event id processed once, final states never change |
| Spying on events | JWT required to connect, own queue only, client messages refused |
| Harassment and brute force | 5 calls a minute, login and registration limits, patients cannot call patients |
| Stolen password hashes | BCrypt for every account. Older plaintext passwords are converted at start-up by `PasswordMigration`, which logs the ids it had to skip. A hash cannot be used as a password |
| Leaks in logs | Audit log (`AUDIT_CALLS`) holds references and ids only: no names, tokens or passwords |
| Leaks to Google, Apple or LiveKit | Push has no name or room. LiveKit knows participants only as `caller` and `receiver` |
| Secrets in memory dumps | `/actuator/heapdump` is disabled |

Nothing is recorded: tokens carry no recording permission and no recording service is deployed. Phone numbers are never read.

## Known limits

- A JWT cannot be revoked before it expires (7 days). Shorten `JWT_TTL_SECONDS` if needed. Changing `JWT_SECRET` logs everyone out.
- An open WebSocket stays open after its JWT expires, until it disconnects.
- `/actuator/**` is still public, as before. Block it in Traefik and let Prometheus use the internal network.

## Encryption: what may be claimed

Media is encrypted **in transit** between each phone and LiveKit (DTLS-SRTP). LiveKit decrypts it to route it, so whoever controls that server could technically access it. **Calls are not end-to-end encrypted: do not say that they are.**

LiveKit's client SDKs support end-to-end encryption, including on React Native. It was left out because the difficulty is the key exchange. If Spring Boot handed out the keys, or public keys that nobody checks, the server could still listen. Doing it properly needs:

1. A key pair created on each device, with the private key kept in Keychain or Keystore.
2. A new media key for each call, encrypted for the receiver's devices.
3. A way for users to verify keys, such as a safety number.
4. Handling of several devices, reinstallation and lost phones.

Treat it as a separate project with its own security review.
