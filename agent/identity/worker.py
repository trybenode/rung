"""Constrained child process; stdin and stdout are the only identity-data channels."""
import base64
import importlib.util
import json
import os
from pathlib import Path
import resource
import sys


def main():
    resource.setrlimit(resource.RLIMIT_CPU, (12, 12))
    try:
        resource.setrlimit(resource.RLIMIT_AS, (1024 * 1024 * 1024, 1024 * 1024 * 1024))
    except (ValueError, OSError):
        # Some macOS hosts do not support this limit. Never silently relax it for real data.
        if os.environ.get("RUNG_IDENTITY_SYNTHETIC_ONLY") != "true":
            raise RuntimeError("memory limit unavailable")
    spec = importlib.util.spec_from_file_location("identity_review", Path(__file__).with_name("document_review.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    request = json.load(sys.stdin)
    if set(request) != {"document", "contentType", "fullName", "dateOfBirth", "documentNumber"}:
        raise ValueError("invalid input")
    document = base64.b64decode(request["document"], validate=True)
    text = module.extract_text(document, request["contentType"])
    result = module.compare_text(text, request["fullName"], request["dateOfBirth"], request["documentNumber"])
    json.dump(result, sys.stdout, separators=(",", ":"))


if __name__ == "__main__":
    try:
        main()
    except Exception:
        sys.exit(1)
