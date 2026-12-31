# Deployment on Ubuntu Server

LiveKit runs from `livekit/docker-compose.yml`, separately from the backend. It joins the existing `traefik-proxy` network, and Traefik supplies the TLS certificates.

## 1. DNS

Create two `A` records pointing to the server, for example `livekit.bdomkikwit.tech` and `turn.bdomkikwit.tech`. If you use Cloudflare, disable its proxy for both.

## 2. Ports

| Port | Use |
|---|---|
| 443/tcp, 80/tcp | Already used by Traefik. Signalling, plus TURN/TLS for restrictive networks |
| 7882/udp | Audio and video |
| 7881/tcp | Audio and video when UDP is blocked |
| 3478/udp | TURN over UDP |

```bash
sudo ufw allow 80,443,7881/tcp
sudo ufw allow 7882,3478/udp
```

Open the same ports in the hosting provider's firewall (Hostinger panel). Docker publishes ports without going through `ufw`, so the provider's firewall is the one that matters. Do not publish 7880 or 6789.

## 3. LiveKit

```bash
cd livekit
cp .env.example .env && chmod 600 .env
openssl rand -hex 32     # run twice: API secret, webhook secret
nano .env
docker compose up -d
docker compose logs -f   # expect "starting LiveKit server"
curl https://livekit.bdomkikwit.tech    # expect: OK
```

`.env` is ignored by Git. LiveKit includes its own TURN server, so Coturn is not needed. Redis is not needed for a single node.

## 4. Backend

Add these to the `.env` used by the root `docker-compose.yml`. The key and secret values must match those in `livekit/.env`.

```dotenv
CALLS_ENABLED=true
JWT_SECRET=<openssl rand -hex 32>
LIVEKIT_URL=wss://livekit.bdomkikwit.tech
LIVEKIT_API_KEY=lobiko
LIVEKIT_API_SECRET=<same as livekit/.env>
LIVEKIT_WEBHOOK_KEY=lobiko-webhook
LIVEKIT_WEBHOOK_SECRET=<same as livekit/.env>
```

Then run `docker compose up -d --build backend`. The GitHub workflow deploys the root compose file on each push to `main`: the variables must exist in that project's environment **before** you set `CALLS_ENABLED=true`.

**Push notifications.** In Firebase, open Project settings, then Service accounts, and generate a key. Put the file on the server outside Git, then:

```yaml
    # backend service in docker-compose.yml
    volumes:
      - /opt/lobiko/firebase.json:/run/secrets/firebase.json:ro
```
```dotenv
FCM_PROJECT_ID=your-project-id
FCM_CREDENTIALS_FILE=/run/secrets/firebase.json
```

For iOS, also upload an APNs key in Firebase, under Cloud Messaging.

## 5. Check

The backend log must show `Appels activés, LiveKit répond`. `Appels activés mais impossibles` means LiveKit is stopped, not on `traefik-proxy`, or uses another key or secret. `Appels désactivés` means `CALLS_ENABLED` did not reach the container.

`GET /api/calls/availability` (with a token) gives the same answer at any time. The web app uses it to enable the call buttons. It does not test DNS, TLS or the media ports: the steps below do.

1. Log in through Swagger with two accounts (`POST /api/auth/login`) and call `POST /api/calls/initiate`.
2. Open <https://meet.livekit.io>, tab "Custom", and enter the `livekitUrl` and `token` from the response.
3. Accept with the second account and join the same way from another network, such as a phone on mobile data.
4. `GET /api/calls/{ref}` must show `IN_PROGRESS`. This proves that webhooks arrive.
5. Test TURN: block outgoing UDP on one client, or use a restrictive Wi-Fi network, and repeat.

## 6. Monitoring

- Prometheus metrics: `http://lobiko-livekit:6789/metrics`, reachable from the `traefik-proxy` network only.
- Audit: `docker logs lobiko-backend | grep AUDIT_CALLS`
- Watch for many `FAILED/CONNECTION_FAILED` (network or TURN) or `LIVEKIT_UNAVAILABLE`.

## 7. Troubleshooting

| Symptom | Likely cause |
|---|---|
| Backend does not start after enabling calls | Missing variable or secret under 32 characters. The log names the property |
| 503 `LIVEKIT_UNAVAILABLE` | LiveKit stopped, or not on `traefik-proxy`. With HTTP 401 in the log, the API secrets differ |
| Calls stay `ACCEPTED` for about a minute, then become `IN_PROGRESS` | Webhooks not arriving. Look for "webhook" in the LiveKit log. 401 means the webhook secrets differ |
| Both sides join but there is no sound | Port 7882/udp closed, or wrong `LIVEKIT_NODE_IP` |
| Fails only on some networks | TURN: check the DNS record and certificate of the TURN domain |
| `requested room does not exist` | Normal after a call has ended |
| WebSocket closes immediately | JWT missing from the CONNECT frame, or expired |
| Everyone gets 429 on login | The backend sees Traefik's IP. Check `SERVER_FORWARD_HEADERS_STRATEGY=NATIVE` |

## 8. Update and roll back

- **Update LiveKit:** change the image version, then `docker compose pull && docker compose up -d`. Calls in progress are cut.
- **Turn calls off:** set `CALLS_ENABLED=false` and restart the backend. Nothing else is affected.
- **Change a secret:** update both `.env` files, then restart both services.
