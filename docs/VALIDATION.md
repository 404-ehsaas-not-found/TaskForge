# Verification report

The source was built and validated on 28 December 2026 in the project creation workspace. These are observed results, not estimates.

| Check | Result |
|---|---|
| Java backend source and tests compile | Passed (Java 21 target, using the workspace JRE's compiler modules) |
| Maven executable Spring Boot JAR packaging | Passed |
| JUnit task-handler, retry and worker tests | **14 passed**, 0 failures, 0 errors |
| PostgreSQL 16.9 schema migration | Passed against a temporary real database |
| PostgreSQL + mocked broker + MockMvc integration tests | **6 passed**, 0 failures, 0 errors |
| Full PostgreSQL/RabbitMQ/Redis Testcontainers suite | **6 skipped**: Docker engine unavailable in this workspace |
| React/TypeScript production build | Passed with npm and Vite |
| YAML/JSON/XML parsing and Python script syntax | Passed |
| Live Docker Compose startup / full broker smoke test | Not run: Docker engine unavailable |
| GitHub Actions or cloud deployment | Not run: no external repository or deployment was created |

The six real-database checks cover transactional dispatch, token fencing, duplicate HTTP submission, rollback on broker publish error, cancellation and manual retry, expired-lease recovery, failure outbox, REST validation, and a race between the dispatcher and a worker. The test broker was mocked for these checks, so they do **not** verify RabbitMQ transport or Redis integration. The separate Docker-backed integration suite and full-stack smoke script are included for that purpose.

The workspace had a Java 21 runtime with compiler modules but no complete JDK installation (no ct.sym or javac CLI). For validation only, Maven was invoked with:

```bash
mvn -Dmaven.compiler.release= -Dmaven.compiler.source=21 -Dmaven.compiler.target=21 verify
```

With a normal full JDK 21 or Java 25, use the standard project command `mvn verify` (no override needed). The source POM retains release 21 as its default.

## Reproduce the database-only checks (optional)

Use a separate **disposable** PostgreSQL database accessible from your local development machine. The suite creates and clears only the `taskforge_sql_test` schema. Do not point it at a production or important database. It needs database privileges to create a schema. For PowerShell:

```powershell
$env:TASKFORGE_TEST_DB_URL="jdbc:postgresql://localhost:5432/taskforge"
$env:TASKFORGE_TEST_DB_USER="taskforge"
$env:TASKFORGE_TEST_DB_PASSWORD="taskforge_dev"
cd backend
mvn -Dit.test=JobStoreExternalIT verify
Remove-Item Env:TASKFORGE_TEST_DB_URL
```

The test class is skipped by default unless TASKFORGE_TEST_DB_URL is set. The SQL-only suite supplements, not replaces, full container integration.

## Next verification on your laptop

1. Run `docker compose config --quiet`.
2. Run `docker compose up -d --build --scale worker=2`.
3. Run `python scripts/smoke_test.py` after API health is UP.
4. Verify `mvn verify` runs the full six container-backed lifecycle tests with Docker enabled.
5. Run `python scripts/benchmark.py` and record actual measured values.
6. Inspect the UI and queue management console and verify all demo scenarios.

Do not present an unverified CI badge, claimed production deployment, or fabricated benchmark number on your resume.
