# infra — production VM config kept in git

Copies of the config that lives only on the production VM, so a rebuilt VM can be set up again.
Secrets are masked (`<REDACTED>`, `<REDACTED_GRAFANA_URL>`, `<GRAFANA_STACK>`); take the real values from the
password manager / Grafana Cloud, never commit them. Snapshot taken 2027-01-02.

| Repo file | VM path | Notes |
|---|---|---|
| `nginx/nginx.conf` | `/etc/nginx/nginx.conf` | gzip, limits |
| `nginx/sites-available/canh-labs.com` | `/etc/nginx/sites-available/canh-labs.com` (linked in `sites-enabled`) | SPA fallback (ADR-0041), HLS from disk (ADR-0042), API limit_conn + `127.0.0.1` upstream, `trace.` proxy to Grafana (`<GRAFANA_STACK>`) |
| `alloy/config.alloy` | `/etc/alloy/config.alloy` | Grafana Alloy metrics/logs; fill the three `url`/`username`/`password` blocks |
| `deploy/deploy-funny-app.sh` | `/opt/CICD/deploy-script/deploy-funny-app.sh` | called by CI (`funnyapp-ci.yml`, "Run deployment script") |
| `systemd/funnyapp.service` | `/etc/systemd/system/funnyapp.service` | starts `my-postgres` + app after reboot (the container has no restart policy) |
| `../api/startServer.sh`, `../api/stopServer.sh` | `/opt/funnyapp/` | JDK 25 path, virtual-thread flags, OTEL agent, graceful stop |
| `../scripts/monitoring/nginx-alert/` | fail2ban jail/filters/action, `cloudflare-realip.conf`, nginx alert units | already tracked there, see its README |

## startServer.sh and secrets

The VM copy of `startServer.sh` still has `OTEL_EXPORTER_OTLP_ENDPOINT` / `OTEL_EXPORTER_OTLP_HEADERS` inline.
The repo copy reads them from `/opt/funnyapp/.env`. Before replacing the VM copy with the repo one, add both
lines to `.env`; without them the app starts without the tracing agent.

## Rebuild checklist

1. JDK 25 at `/opt/jdk/jdk-25`; Docker; `my-postgres` from `pgvector/pgvector:pg17-bookworm`.
2. `/opt/funnyapp/{.env,startServer.sh,stopServer.sh,logs,pid,backup}`; `/opt/CICD/deploy-script/deploy-funny-app.sh`.
3. nginx + certbot certificates, then the files above; `nginx -t && systemctl reload nginx`.
4. Alloy with the filled config; fail2ban from `scripts/monitoring/nginx-alert/`.
5. `systemctl enable funnyapp` for start after reboot.
