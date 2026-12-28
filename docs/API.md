# REST API reference

Base URLs: `http://localhost:8080/api` (direct), `http://localhost:3000/api` (dashboard proxy).

No authentication in this local prototype. Never give the API a public address. All JSON is UTF-8.

## Endpoints

| Method | Path | Description |
|---|---|---|
| POST | /jobs | Create a job (201 Created) |
| GET | /jobs | Paginated list, newest first |
| GET | /jobs/stats | Counts by status and TOTAL |
| GET | /jobs/{id} | Job record and result |
| GET | /jobs/{id}/logs | Newest 200 execution log entries |
| POST | /jobs/{id}/cancel | Cancel a scheduled, queued or retry-wait job |
| POST | /jobs/{id}/retry | Restart a failed or cancelled job |
| GET | /actuator/health | Health (outside /api) |
| GET | /actuator/metrics | Metric names (direct API; worker metrics on worker process) |

## Create

```http
POST /api/jobs
Content-Type: application/json
Idempotency-Key: report-2026-01
```

```json
{
  "name": "Generate numeric report",
  "type": "REPORT",
  "payload": {"values": [10, 20, 30]},
  "priority": 8,
  "maxAttempts": 3
}
```

- `name`: nonblank, max 120 characters
- `type`: WORD_COUNT, CHECKSUM, REPORT, WAIT, FAIL_ONCE, FAIL_ALWAYS
- `payload`: JSON object, encoded length max 16,000 characters, validated by task type
- `priority`: optional integer 0–9, default 5
- `maxAttempts`: optional integer 1–5, default 3 (initial attempt included)
- `runAt`: optional ISO-8601 instant, e.g. `2027-01-01T10:00:00Z`; future up to 366 days. Omitting or past time makes the job due immediately.
- `Idempotency-Key`: optional 1–120 chars. Repeat the same key and same request body (including JSON field order within the payload) to recover the original job ID. Different request with same key returns 409. A new key represents a different submission. No key means independent submission.
- Response: 201 with Location header and Job body. Replayed request also returns 201 and the same job ID; status may have progressed.

Example (bash, Git Bash or WSL):

```bash
curl -X POST http://localhost:8080/api/jobs \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: sample-01' \
  -d '{"name":"Count words","type":"WORD_COUNT","payload":{"text":"hello world"},"priority":5,"maxAttempts":3}'
```

PowerShell alternative:

```powershell
$body = @{name="Count words";type="WORD_COUNT";payload=@{text="hello world"};priority=5;maxAttempts=3} | ConvertTo-Json -Depth 5
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/jobs" -ContentType "application/json" -Body $body
```

Illustrative response (times and ID vary):

```json
{
  "id": "b32e9cf9-b0bb-4098-8617-815c761b601f",
  "name": "Count words",
  "type": "WORD_COUNT",
  "payload": {"text": "hello world"},
  "priority": 5,
  "status": "SCHEDULED",
  "maxAttempts": 3,
  "attempts": 0,
  "createdAt": "2027-01-01T09:00:00Z",
  "updatedAt": "2027-01-01T09:00:00Z",
  "nextRunAt": "2027-01-01T09:00:00Z"
}
```

After completion, `status` becomes SUCCEEDED, `attempts` becomes 1 and `result` is `{"words":2,"characters":11}`. The selected worker ID and timestamps appear when available. Missing/null optional fields may be omitted. Scheduling/worker tokens are intentionally internal.

## List query parameters

`GET /api/jobs?status=SUCCEEDED&type=REPORT&search=weekly&page=0&size=12`

All filters are optional. Page is zero-based (0–10000), size 1–100 (default 25). Search matches literal substrings of name or job UUID. Status enum: SCHEDULED, QUEUED, RUNNING, RETRY_WAIT, SUCCEEDED, FAILED, CANCELLED. Returns `{"items":[...],"total":42,"page":0,"size":12}`. A rapidly changing dataset can cause minor differences between the list and count; they are separate reads.

## Errors

- 400: invalid input, payload, enum, timestamp, UUID or pagination
- 404: unknown job
- 409: conflicting idempotency key or invalid state transition
- 500: unexpected server/infrastructure errors (inspect local logs)

Validation responses use a Problem Details JSON object with `status`, `title`, and `detail`.

Cancellation does not interrupt a running job. Manual retry resets the attempt count and clears the prior result/error; execution log history remains. Previously published failure events are historical and are not deleted. Running jobs cannot be manually retried.

See `scripts/requests.http` for an IDE-ready request collection.
