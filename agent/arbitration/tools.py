"""Scoped read-only callbacks: the backend authorizes and supplies each excerpt."""
import re
import time
from urllib.parse import urlparse
import httpx

HASH = re.compile(r"^[0-9a-f]{64}$")


class BackendTools:
    def __init__(self, base_url: str, run_id: str, token: str):
        url = urlparse(base_url)
        if url.scheme != "https" and not (url.scheme == "http" and url.hostname in {"localhost", "127.0.0.1", "::1"}):
            raise ValueError("backend URL must use HTTPS or loopback")
        self.base_url = base_url.rstrip("/")
        self.run_id = run_id
        self.token = token
        self.deadline = None

    def set_deadline(self, deadline: float):
        self.deadline = deadline

    def _request(self, path: str, method: str):
        remaining = 5.0 if self.deadline is None else min(5.0, self.deadline - time.monotonic())
        if remaining <= 0:
            raise TimeoutError("investigation deadline exceeded")
        with httpx.Client(timeout=remaining, follow_redirects=False, trust_env=False) as client:
            response = client.request(method, f"{self.base_url}/internal/agent/runs/{self.run_id}/{path}",
                                      headers={"Authorization": f"Bearer {self.token}"})
            response.raise_for_status()
            if len(response.content) > 12000:
                raise ValueError("backend tool response too large")
            return response.json()

    def claim(self):
        return self._request("claim", "POST")

    def check(self):
        return self._request("check", "GET")

    def read_evidence(self, digest: str):
        if not isinstance(digest, str) or not HASH.fullmatch(digest):
            raise ValueError("invalid evidence hash")
        return self._request(f"evidence/{digest}", "GET")
