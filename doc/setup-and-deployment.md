# Setup & Deployment Guide

Local development, Docker stack, GitHub Actions CI/CD, and production secrets.

---

## 1. Prerequisites

* Java 25 (Temurin), Node 20+, Docker, Task ([taskfile.dev](https://taskfile.dev))
* GitHub account with access to this repo

---

## 2. Local development

```bash
cp .env.example .env
# edit AUTOCASE_ADMIN_EMAIL at minimum

task db:up          # Postgres on localhost:5433
task mail:up        # Mailpit SMTP 1025 + UI http://localhost:8025
task backend        # http://localhost:8080
task frontend       # http://localhost:5173
# or: task dev
```

OTP codes land in Mailpit, not Gmail, when `SPRING_MAIL_HOST=127.0.0.1`.

---

## 3. Full Docker stack (local / VM)

Builds backend + frontend images and runs db, mailpit, API, and nginx UI:

```bash
cp .env.example .env
task stack:up
# App:      http://localhost
# API:      http://localhost:8080
# Mailpit:  http://localhost:8025

task stack:logs
task stack:down
```

Compose profiles:

| Profile | Services |
|---------|----------|
| (default) | `db` only (`task db:up`) |
| `mail` | Mailpit |
| `app` / `full` | backend + frontend (+ db; full also starts mailpit) |

---

## 4. GitHub Actions CI/CD

### CI (`.github/workflows/ci.yml`)

On every push/PR to `main`:

1. Compile + test backend  
2. Build frontend  
3. On push to `main`: build & push images to **GHCR**  
   - `ghcr.io/<owner>/autocase-backend:latest`  
   - `ghcr.io/<owner>/autocase-frontend:latest`

Package visibility: GitHub → Packages → each image → Package settings → change to Private/Public as needed. Grant the repo **read/write** packages permission (workflow already requests `packages: write`).

### Deploy (`.github/workflows/deploy.yml`)

Manual **Actions → Deploy → Run workflow** (staging / production):

1. Builds a deploy bundle (compose + `.env`)
2. Validates compose
3. If secrets `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY` are set → SCP + remote `docker compose up -d`
4. Otherwise uploads an artifact you can apply on any host:

```bash
# on the server
cd ~/autocase
docker login ghcr.io
docker compose --env-file .env pull
docker compose --env-file .env up -d
```

---

## 5. GitHub Environments & secrets

Create environments **staging** and **production**, then add:

### Secrets

| Secret | Purpose |
|--------|---------|
| `AUTOCASE_JWT_SECRET` | Long random JWT signing key |
| `AUTOCASE_ADMIN_EMAIL` | Bootstrap admin email |
| `POSTGRES_PASSWORD` | DB password |
| `AUTOCASE_AI_API_KEY` | Optional OpenAI key |
| `AUTOCASE_MICROSOFT_CLIENT_ID` / `_SECRET` | Optional SSO |
| `SPRING_MAIL_PASSWORD` | Optional real SMTP |
| `DEPLOY_HOST` / `DEPLOY_USER` / `DEPLOY_SSH_KEY` | Optional SSH deploy |

### Variables

| Variable | Example |
|----------|---------|
| `AUTOCASE_PUBLIC_BASE_URL` | `https://api.yourdomain.com` |
| `AUTOCASE_FRONTEND_BASE_URL` | `https://app.yourdomain.com` |
| `AUTOCASE_AI_PROVIDER` | `stub` or `openai` |
| `AUTOCASE_SSO_ENABLED` | `false` / `true` |
| `ENABLE_SSH_DEPLOY` | `true` to enable SCP/SSH steps |

Without SSH secrets/vars, Deploy still validates compose and uploads a **deploy-bundle** artifact.

---

## 6. Integrations after deploy

Connect from the UI (Integrations), not only env:

* **Jira** — site root + email + API token  
* **GitHub / GitLab** — personal access tokens  

OAuth apps are optional when using PAT connect.

---

## 7. Manual build (without Task)

```bash
# backend jar
cd backend && ./gradlew bootJar -x test

# frontend static
cd frontend && npm ci && npm run build

# images
docker build -t autocase-backend ./backend
docker build -t autocase-frontend ./frontend
```
