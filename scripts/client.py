"""Tiny standard-library API client used by the demo, smoke and benchmark scripts."""
import json
import urllib.request
import urllib.error
import time
import uuid

TERMINAL = {"SUCCEEDED", "FAILED", "CANCELLED"}

class Client:
    def __init__(self, base):
        self.base = base.rstrip("/")

    def request(self, path, data=None, method=None, key=None):
        body = json.dumps(data).encode() if data is not None else None
        headers = {"Content-Type": "application/json"}
        if key:
            headers["Idempotency-Key"] = key
        req = urllib.request.Request(self.base + path, data=body, headers=headers, method=method)
        with urllib.request.urlopen(req, timeout=15) as res:
            return json.load(res)

    def ready(self, timeout):
        start = time.monotonic()
        while time.monotonic() - start < timeout:
            try:
                if self.request("/actuator/health").get("status") == "UP":
                    return
            except (OSError, ValueError):
                pass
            time.sleep(2)
        raise TimeoutError("API did not become healthy. Inspect docker compose logs api.")

    def submit(self, name, task_type, payload, priority=5, max_attempts=3, run_at=None, key=None):
        body = {"name": name, "type": task_type, "payload": payload, "priority": priority, "maxAttempts": max_attempts}
        if run_at:
            body["runAt"] = run_at
        return self.request("/api/jobs", body, key=key or str(uuid.uuid4()))

    def job(self, job_id):
        return self.request(f"/api/jobs/{job_id}")

    def await_terminal(self, job_id, timeout=45):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            job = self.job(job_id)
            if job["status"] in TERMINAL:
                return job
            time.sleep(0.4)
        raise TimeoutError(f"Job {job_id} did not finish")
