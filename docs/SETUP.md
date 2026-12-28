# Setup guide

## A. Docker Desktop (recommended on Windows 11)

1. Install Docker Desktop with WSL 2 support, then start it. Verify in PowerShell:

   ```powershell
   docker --version
   docker compose version
   docker info
   ```

   If Docker reports an engine/daemon error, start Docker Desktop and wait until it is ready.

2. Extract the ZIP into a normal development directory, e.g. `D:\Programming\TaskForge`. Open that directory in VS Code or IntelliJ, or open PowerShell there. Verify `Get-ChildItem` shows `compose.yaml` and both project directories.
3. The default configuration is sufficient. Optionally copy `.env.example` before changing ports or credentials:

   ```powershell
   Copy-Item .env.example .env
   ```

   Do not commit `.env`. Values ending in `_dev` are example credentials. Changing a database or broker password after its persistent volume has been initialised requires rotating credentials in the service too, or resetting disposable volumes.

4. Build and start:

   ```powershell
   docker compose up -d --build --scale worker=2
   docker compose ps
   docker compose logs -f api worker
   ```

   Stop following logs with Ctrl+C; this does not stop the stack. Building downloads images and dependencies; allow time for the first startup. Wait for http://localhost:8080/actuator/health to report UP.

5. Visit http://localhost:3000. From the dashboard, use Create job. Choose Word count and submit the sample payload. It should become Succeeded. Open View to see the result and chronological history (newest entries first).

6. Optional demo and end-to-end checks:

   ```powershell
   py scripts/demo.py
   py scripts/smoke_test.py
   ```

   Replace `py` with `python` or `python3` as installed.

## B. Port conflicts

The example ports are bound to 127.0.0.1. If you already use Docker PostgreSQL on 5432 or another Spring Boot app on 8080, copy `.env.example` to `.env` and change only the relevant host ports, for example:

```dotenv
POSTGRES_PORT=5433
API_PORT=8085
DASHBOARD_PORT=3001
```

Compose service-to-service URLs remain unchanged. The dashboard proxy still calls the api container's port 8080. Visit http://localhost:3001 and pass `--base http://127.0.0.1:8085` to scripts. The example `requests.http` uses default port 8080; update it when needed. Recreate services using `docker compose up -d --build --scale worker=2`.

## C. Run Java and React from your IDE

Prerequisites: a full JDK 21 or later (for example, Temurin 25 on your laptop), Maven 3.9+, Node 22+, Docker. Use the services only:

```bash
docker compose up -d postgres rabbitmq redis
```

Open `backend/pom.xml` as a Maven project in IntelliJ IDEA. Select your JDK (Java 21 target) and ensure Maven uses the same JDK. Run `com.taskforge.TaskForgeApplication`. The local defaults turn on API, scheduler and worker within one app. Set the environment variables below if you changed host ports.

Alternatively:

```bash
cd backend
mvn spring-boot:run
```

In a separate terminal:

```bash
cd frontend
npm ci
npm run dev
```

Visit http://localhost:5173. Vite forwards /api and /actuator to localhost:8080. Edit `frontend/vite.config.ts` if the Java server runs on another port.

Local backend configuration (PowerShell example; set before running Maven or in the IntelliJ run configuration):

```powershell
$env:DB_URL="jdbc:postgresql://localhost:5433/taskforge"
$env:DB_USER="taskforge"
$env:DB_PASSWORD="taskforge_dev"
$env:RABBIT_HOST="localhost"
$env:RABBIT_PORT="5672"
$env:RABBIT_USER="taskforge"
$env:RABBIT_PASSWORD="taskforge_dev"
$env:REDIS_HOST="localhost"
$env:REDIS_PORT="6379"
mvn spring-boot:run
```

Do not start the full Compose API and a local Java process on the same port simultaneously.

## D. Useful operating commands

| Command | Use |
|---|---|
| `docker compose ps` | Check containers and health |
| `docker compose logs -f api worker` | Follow logs |
| `docker compose logs rabbitmq postgres redis` | Diagnose infrastructure |
| `docker compose up -d --scale worker=4` | Increase to 4 worker containers |
| `docker compose stop worker` | Pause processing, retaining queued jobs |
| `docker compose up -d --scale worker=2 worker` | Resume workers |
| `docker compose restart api` | Restart scheduler/API |
| `docker compose down` | Stop services, keep persistent data |
| `docker compose down -v` | **Destructive:** delete database and queue volumes |

Each worker has two consumer threads by default. Set WORKER_CONCURRENCY in .env and recreate containers to adapt it. With 2 worker containers and 2 consumers each, up to 4 bounded jobs may execute concurrently. The worker container names/hostnames appear in job history.

## E. Troubleshooting

| Symptom | Check |
|---|---|
| Docker not found | Docker Desktop/Compose install and PATH |
| Port already used | Change host port in .env, restart stack |
| API health not UP | `docker compose logs api postgres rabbitmq`; inspect migrations and credentials |
| Dashboard shows API unavailable | Wait for API readiness, confirm services are running; restart frontend if API was recreated and proxy retains an old IP |
| Jobs remain Scheduled | API scheduler enabled? Check API logs for database or broker failures |
| Jobs remain Queued | Check worker replicas, broker queue consumers, worker logs |
| Jobs remain Running | Worker may be offline; lease recovery occurs after timeout once scheduler is operating |
| Redis stops | Scheduler falls back to database locking; Redis health is deliberately not a prerequisite for API health |
| Tests skipped in Maven verify | Start Docker; Testcontainers integration tests require a compatible Docker engine |
| Maven cannot resolve artifacts | Check network and Maven settings; use a supported JDK rather than weakening TLS validation |
| Frontend npm ci fails | Use Node >=22.12; ensure package-lock.json is present |

When asking for help, share the exact command, terminal output and relevant container logs; avoid sharing secrets.

## F. First-run learning checklist

- Create a report and inspect its payload/result.
- Schedule a job a minute ahead; check that it is not dispatched early.
- Observe transient retry and terminal failure.
- Compare worker IDs on multiple jobs.
- Review database jobs and job_logs tables.
- Open the broker's management console and inspect queue counts.
- Run automated tests and benchmark on your own hardware.
