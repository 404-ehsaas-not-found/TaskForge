# TaskForge Deployment Guide

This guide describes the configuration, startup, operation and
maintenance of TaskForge using Docker Compose.

## 1. Prerequisites

- Docker Engine or Docker Desktop
- Docker Compose with support for the `!reset` YAML tag
- Git
- PowerShell for the Windows configuration commands below
- Recommended system memory: 8 GB or more

## 2. Clone the Repository

```bash
git clone https://github.com/404-ehsaas-not-found/TaskForge.git
cd TaskForge
```

## 3. Deployment Modes

TaskForge supports two deployment configurations.

| Feature | Development | Protected |
|---|---|---|
| Authentication | Disabled | Enabled |
| CSRF header enforcement | Disabled | Enabled |
| API rate limiting | Disabled | Enabled |
| Infrastructure host ports | Loopback-bound | Not published |
| Credentials | Development defaults | Custom credentials |
| Memory limits | Optional | Optional |
| Intended use | Local development | Protected local deployment |

## 4. Development Deployment

Start the application with two workers:

```bash
docker compose up -d --build --scale worker=2
```

Access the application at:

http://localhost:3000

Stop the application:

```bash
docker compose down
```

Development mode must not be exposed publicly.

## 5. Protected Deployment Configuration

### 5.1 Configure Environment Variables

Create a protected environment file:

```powershell
Copy-Item .env.example .env.secure
```

Generate two independent random passwords:

```powershell
function New-RandomSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()

    try {
        $rng.GetBytes($bytes)
        return [BitConverter]::ToString($bytes).Replace("-", "").ToLower()
    }
    finally {
        $rng.Dispose()
    }
}

New-RandomSecret
New-RandomSecret
```

Assign one generated password to DB_PASSWORD and the other to
RABBIT_PASSWORD in .env.secure.

Never commit this file or share its contents.

### 5.2 Configure Gateway Authentication

Create the authentication directory:

```powershell
New-Item -ItemType Directory -Force deploy/auth
```

Generate a bcrypt-hashed password using the Apache HTTP Server image:

```powershell
docker run --rm -it -v "${PWD}/deploy/auth:/auth" httpd:2.4-alpine htpasswd -cB /auth/.htpasswd taskforge
```

Enter and confirm a strong password when prompted.

The gateway username is taskforge.

The authentication file is excluded from version control.

### 5.3 Validate the Configuration

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml config --quiet
```

### 5.4 Start the Protected Deployment

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --build --scale worker=2
```

Access the dashboard at:

http://localhost:3000

Authenticate using the configured gateway credentials.

Stop the development deployment first if it is already using
host port 3000.

## 6. Service Architecture

| Service | Responsibility | Published Host Port |
|---|---|---|
| Nginx | Frontend and security gateway | 3000 (loopback only) |
| Spring Boot API | Job management and scheduling | None |
| Workers | Distributed job execution | None |
| PostgreSQL | Persistent job and execution records | None |
| RabbitMQ | Message delivery and dead-letter queue | None |
| Redis | Distributed coordination | None |

All backend services communicate through the internal Docker network.

## 7. Worker Scaling

Increase the number of workers:

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --scale worker=4
```

Reduce the number of workers:

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --scale worker=2
```

Ensure sufficient memory is available before increasing worker count.
Avoid scaling down during active execution where possible.

## 8. Monitoring and Administration

### Container Status

```powershell
docker ps --filter "name=taskforge-secure"
```

### Resource Consumption

```powershell
docker stats --no-stream
```

### API Logs

```powershell
docker logs --tail 100 taskforge-secure-api-1
```

### Worker Logs

```powershell
docker logs --tail 100 taskforge-secure-worker-1
```

### Gateway Logs

```powershell
docker logs --tail 100 taskforge-secure-frontend-1
```

### RabbitMQ Queue Status

```powershell
docker exec taskforge-secure-rabbitmq-1 rabbitmqctl list_queues name messages_ready messages_unacknowledged consumers
```

## 9. Security Verification

Unauthenticated gateway requests should return HTTP 401:

```powershell
curl.exe -s -o NUL -w "%{http_code}" http://localhost:3000/api/jobs
```

Authenticated gateway requests should return HTTP 200:

```powershell
curl.exe -s -o NUL -w "%{http_code}" -u taskforge http://localhost:3000/api/jobs
```

Direct access through the previously published backend port
should fail, provided no unrelated service occupies that port:

```powershell
curl.exe -sS --connect-timeout 5 -o NUL -w "%{http_code}" http://localhost:8080/api/jobs
```

If API_PORT was overridden in the development environment,
also verify that the previously configured host port is
no longer accessible when running only the protected deployment.

## 10. Shutdown and Restart

### Safe Shutdown

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml down
```

### Restart

```powershell
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --scale worker=2
```

Do not use `docker compose down -v` unless permanent deletion
of the deployment's persistent volumes is intended.

Development and protected deployments use separate Compose
project names and persistent volumes.

## 11. Troubleshooting

| Problem | Possible Cause | Resolution |
|---|---|---|
| HTTP 401 | Missing or invalid credentials | Verify gateway credentials |
| HTTP 403 | Missing security header | Verify frontend or API request headers |
| HTTP 429 | API rate limit exceeded | Reduce request frequency |
| HTTP 502 | API unavailable or stale upstream address | Check API status and restart gateway if necessary |
| Jobs remain queued | Workers unavailable | Check worker status and RabbitMQ queues |
| Database authentication failure | Credentials differ from initialized volume | Restore matching credentials or perform controlled password rotation |
| Port already in use | Another deployment is running | Stop the conflicting deployment |
| Container memory exhaustion | Insufficient memory | Review resource limits and worker count |

Changing environment passwords alone does not automatically
rotate credentials in existing PostgreSQL or RabbitMQ volumes.

## 12. Deployment Limitations

The protected configuration is intended for controlled local
operation and further deployment preparation.

Before public deployment, additional measures are required:

- HTTPS termination and certificate management
- Host firewall configuration
- Secure remote access
- Automated backups and recovery procedures
- Dependency and vulnerability scanning
- Production monitoring and alerting
- Sustained workload testing
- Appropriate user-level authorization for multi-user access

The application uses a single gateway authentication boundary
and does not implement multi-tenant authorization.

Cloud deployment has not yet been completed.
