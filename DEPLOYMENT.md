# Psst Backend — Deployment

Target: a single Hetzner Cloud VPS running three containers — Caddy (HTTPS), the Ktor app,
and PostgreSQL. Caddy is the only one with published ports.

Replaces the old Railway + MongoDB guide; this project uses PostgreSQL.

## What you need first

| Thing | Notes |
|---|---|
| Hetzner server | CX23 (2 vCPU / 4 GB) is enough. Ubuntu 24.04. |
| Domain | An `A` record, e.g. `api.yourdomain.com`, pointing at the server IP. Required: Let's Encrypt will not issue a certificate for a bare IP, and Android blocks cleartext HTTP. |
| Resend API key | Free tier. Verify the domain in Resend so mail is sent from `noreply@yourdomain.com`. |
| `firebase-adminsdk.json` | From the Firebase console. Never committed. |

Confirm DNS has propagated before deploying, or Caddy's first certificate request fails:

```
dig +short api.yourdomain.com
```

## Server setup

As root on a fresh Ubuntu 24.04 box:

```
apt update && apt upgrade -y
curl -fsSL https://get.docker.com | sh
```

Lock the firewall down to SSH and HTTP(S). Do this in the Hetzner Cloud console (Firewalls),
so the rules survive a rebuild: allow inbound TCP 22, 80, 443 and nothing else.

## Deploy

```
git clone https://github.com/ilkinbayramof/NinjaTalkBackend.git /opt/psst
cd /opt/psst
cp .env.example .env
```

Fill in `.env`. Generate the two secrets with `openssl rand -base64 36`.

Put the Firebase credentials where the compose file expects them:

```
mkdir -p secrets
# copy firebase-adminsdk.json into secrets/ via scp, then:
chmod 600 secrets/firebase-adminsdk.json
```

Then:

```
docker compose up -d --build
docker compose logs -f app
```

The first build takes a few minutes (Gradle downloads its dependencies). The app creates and
migrates its own tables on boot — `DatabaseFactory.init()` is idempotent, so restarts are safe.

Check it:

```
curl https://api.yourdomain.com/
```

Should answer `NinjaTalk Backend is running!` over a valid certificate.

## Point the apps at it

Three files hardcode the base URL; miss one and you get a 404 from a stale host:

- `composeApp/src/androidMain/kotlin/com/ilkinbayramov/psst/utils/AppConfig.android.kt`
- `composeApp/src/androidMain/kotlin/com/ilkinbayramov/psst/data/ApiClient.android.kt`
- `composeApp/src/iosMain/kotlin/com/ilkinbayramov/psst/utils/AppConfig.ios.kt`

Set each to `https://api.yourdomain.com`. WebSocket URLs derive from it automatically
(`WebSocketManager` rewrites `https` to `wss`), so there is nothing else to change.

## Updating

```
cd /opt/psst && git pull && docker compose up -d --build
```

Profile photos live in the `uploads` volume and survive rebuilds. Database data lives in
`pgdata`. Neither is touched by `up -d --build`.

## Backups

`/usr/local/bin/psst-backup` dumps the database to `/opt/psst/backups`, discards anything
older than 14 days, and refuses to keep a dump that came out suspiciously small. `cron.d`
runs it daily at 03:30 UTC and appends to `/var/log/psst-backup.log`.

Run it by hand before any deploy that changes the schema:

```
ssh root@<server> psst-backup
```

To restore:

```
zcat /opt/psst/backups/psst_<stamp>.sql.gz | docker compose exec -T db psql -U postgres ninjatalk
```

The dumps sit on the same disk as the database, so they survive a bad migration or a mistaken
delete, not the loss of the server. Copying them off the machine, or paying for Hetzner's own
backups (20% of the server price), is what covers that.

## Environment variables

See `.env.example` for the full list. Two behave differently from before:

- `JWT_SECRET` — **the app now refuses to start without it.** The old hardcoded fallback is
  public in this repository, so anyone could forge a token for any account. For local
  development set `ALLOW_INSECURE_DEFAULTS=true` to get the old behaviour back.
- `APP_BASE_URL` — the public address used to build password-reset links. Set automatically
  from `DOMAIN` by the compose file. Without it the links point at `localhost` and are dead
  on the user's phone.

## Local development

```
ALLOW_INSECURE_DEFAULTS=true ./gradlew run
```

Expects PostgreSQL on `localhost:5432` (database `ninjatalk`, user/password `postgres`).
Mail goes through Resend. `SMTP_USERNAME` is the literal word `resend`, `SMTP_PASSWORD` is the
API key, and `SMTP_FROM_EMAIL` is the address recipients see — it must be on a domain verified
with Resend. Use port **2465**, not 465: Hetzner blocks outbound 25 and 465 on new accounts.

Set `REPORT_EMAIL` to the inbox that should receive user reports. Every report is also stored in
the `reports` table.

## Handling reports

From `/opt/psst` on the server:

```
scripts/psst-moderate reports          # open reports
scripts/psst-moderate chat <report>    # the reported conversation
scripts/psst-moderate ban <user>       # close the account, effective immediately
scripts/psst-moderate unban <user>
scripts/psst-moderate close <report>   # mark the report as handled
scripts/psst-moderate underage         # accounts registered before the 18+ check existed
```

A banned account is signed out, cannot sign in, disappears from discovery and gets no pushes. Its
e-mail address stays taken, so the same address cannot register again.

With no SMTP variables set, reset e-mails are not sent — the link is printed to the console
instead, which is what you want locally.
