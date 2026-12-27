# Digital Legacy Platform

Families create, publish and share online obituaries and memorial pages.
Kong, Spring Boot, React, PostgreSQL, S3-compatible storage, Auth0 and M-Pesa.

## Run it

1. Set up Auth0: [docs/AUTH0.md](docs/AUTH0.md).
2. `cp .env.example .env` and fill it in.
3. `docker compose up --build`
4. Open http://localhost:8000

With `PAYMENTS_PROVIDER=mock` every payment succeeds (numbers ending in 000 fail).

## Develop

    cd services/core && mvn verify          # needs PostgreSQL (DB_URL, DB_USER, DB_PASSWORD)
    cd frontend && npm install && npm run dev

### Fully local Docker development

The local stack uses the configured custom M-Pesa integration and no external Auth0 tenant:

    docker compose -f compose.local.yml up -d --build
    powershell -ExecutionPolicy Bypass -File scripts/local-e2e.ps1

Open http://localhost:8000. Authenticated browser flows require an Auth0 tenant; local
API/backend flows are covered by the Dockerized Maven test suite.

The supplied SeaweedFS and M-Pesa values can be stored in ignored `.env`; Compose reads it automatically.
The local Compose stack uses SeaweedFS 4.44 and custom M-Pesa; do not use the Niajiri
callback URL for obituary payments because callbacks must target the obituary deployment.

## Layout

| Path | What |
|---|---|
| `services/core/` | API and public memorial pages |
| `services/notification/` | Sends queued email |
| `frontend/shell/` | Sign-in and navigation |
| `frontend/family/` | Family micro-frontend |
| `frontend/admin/` | Admin micro-frontend |
| `frontend/shared/` | API client, types, styles |
| `infra/` | Kong and Prometheus configuration |
| `docs/` | [Design](docs/DESIGN.md), [Auth0](docs/AUTH0.md), [status and gaps](docs/STATUS.md) |
| `insight/` | Source URS/system-design PDFs used for implementation planning |
