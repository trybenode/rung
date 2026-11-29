"""Run local identity comparison in a credential-free, time-limited child process."""
import json
import os
from pathlib import Path
import subprocess
import sys


def compare(context: str) -> dict:
    if len(context.encode("utf-8")) > 2_900_000:
        raise ValueError("identity context too large")
    script = str(Path(__file__).with_name("worker.py").resolve())
    environment = {"PATH": "/usr/bin:/bin:/opt/homebrew/bin", "HOME": "/nonexistent", "LANG": "C.UTF-8"}
    if os.environ.get("RUNG_IDENTITY_SYNTHETIC_ONLY") == "true":
        environment["RUNG_IDENTITY_SYNTHETIC_ONLY"] = "true"
    try:
        result = subprocess.run([sys.executable, "-I", script], input=context.encode("utf-8"),
                                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=18,
                                check=True, shell=False, env=environment, cwd="/")
        if len(result.stdout) > 4096:
            raise ValueError("identity result too large")
        value = json.loads(result.stdout)
        if set(value) != {"nameMatch", "dateOfBirthMatch", "documentNumberMatch", "assurance", "humanReviewRequired"}:
            raise ValueError("invalid identity result")
        return value
    except (OSError, subprocess.SubprocessError, ValueError) as exc:
        raise ValueError("local identity comparison unavailable") from exc
