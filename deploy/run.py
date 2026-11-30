"""Run the testnet backend and its loopback-only agent as one service."""
import os
import base64
import signal
import subprocess
import sys
import time
from urllib.parse import parse_qs, urlparse
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import load_der_private_key, load_der_public_key

AGENT_KEYS = (
    "RUNG_AGENT_PUBLIC_KEY_B64", "GROQ_API_KEY", "GROQ_MODEL",
    "RUNG_AI_INPUT_USD_PER_MILLION", "RUNG_AI_OUTPUT_USD_PER_MILLION",
    "RUNG_AI_MAX_USD_PER_REQUEST",
)


def prepare_environment(source):
    required = ("DATABASE_URL", "DATABASE_USERNAME", "DATABASE_PASSWORD", "RUNG_JWT_SECRET",
                "RUNG_AUTH_DOMAIN", "RUNG_CORS_ALLOWED_ORIGINS", "RUNG_AGENT_PRIVATE_KEY_B64",
                "STELLAR_RPC_URL", "STELLAR_READ_SOURCE", "ESCROW_CONTRACT_ID",
                "STELLAR_DEPLOYMENT_LEDGER", "RUNG_ADMIN_ADDRESSES", "RUNG_ARBITER_ADDRESSES") + AGENT_KEYS
    missing = [key for key in required if not source.get(key, "").strip()]
    if missing:
        raise ValueError("Missing required configuration: " + ", ".join(missing))
    if source.get("RUNG_AUTH_NETWORK", "testnet") != "testnet":
        raise ValueError("Hosted demo is testnet only")
    try:
        private = load_der_private_key(base64.b64decode(source["RUNG_AGENT_PRIVATE_KEY_B64"], validate=True), password=None)
        public = load_der_public_key(base64.b64decode(source["RUNG_AGENT_PUBLIC_KEY_B64"], validate=True))
        if (not isinstance(private, rsa.RSAPrivateKey) or not isinstance(public, rsa.RSAPublicKey)
                or private.key_size < 2048 or private.public_key().public_numbers() != public.public_numbers()):
            raise ValueError()
    except Exception:
        raise ValueError("Agent signing keys must be a matching RSA keypair of at least 2048 bits") from None
    for key in ("RUNG_IDENTITY_ENABLED", "RUNG_IDENTITY_LOCAL_OCR_ENABLED"):
        if source.get(key, "false").lower() != "false":
            raise ValueError("Identity processing must remain disabled")
    database_url = source["DATABASE_URL"]
    parsed_database = urlparse(database_url.removeprefix("jdbc:"))
    database_options = parse_qs(parsed_database.query)
    if (not database_url.startswith("jdbc:postgresql://") or not parsed_database.hostname or parsed_database.username or parsed_database.password
            or database_options.get("sslmode") != ["verify-full"]
            or database_options.get("sslfactory", ["org.postgresql.ssl.DefaultJavaSSLFactory"]) != ["org.postgresql.ssl.DefaultJavaSSLFactory"]
            or "sslhostnameverifier" in database_options):
        raise ValueError("Hosted database must use a PostgreSQL JDBC URL with sslmode=verify-full")
    if not source["STELLAR_DEPLOYMENT_LEDGER"].isdigit() or int(source["STELLAR_DEPLOYMENT_LEDGER"]) < 1:
        raise ValueError("A valid contract deployment ledger is required")
    for origin in source["RUNG_CORS_ALLOWED_ORIGINS"].split(","):
        parsed = urlparse(origin.strip())
        if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password or parsed.path not in ("", "/") or parsed.query or parsed.fragment:
            raise ValueError("Hosted CORS origins must be HTTPS origins")
    port = source.get("PORT", "10000")
    if not port.isdigit() or not 1 <= int(port) <= 65535:
        raise ValueError("Invalid PORT")
    if source.get("RUNG_SETTLEMENT_ENABLED", "false").lower() == "true" and not source.get("ARBITER_SECRET_KEY", "").strip():
        raise ValueError("Settlement requires a dedicated testnet arbiter key")
    backend = source.copy()
    for key in AGENT_KEYS:
        backend.pop(key, None)
    backend.update({"RUNG_AUTH_NETWORK": "testnet", "RUNG_AGENT_URL": "http://127.0.0.1:8091",
                    "RUNG_IDENTITY_ENABLED": "false", "SERVER_PORT": port,
                    "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE": "3", "SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE": "0"})
    if "sslfactory" not in database_options:
        backend["DATABASE_URL"] += "&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
    agent = {key: source[key] for key in AGENT_KEYS}
    for key in ("PATH", "LANG", "LC_ALL", "SSL_CERT_FILE", "SSL_CERT_DIR"):
        if source.get(key):
            agent[key] = source[key]
    agent.update({"PYTHONPATH": "/app/agent", "PYTHONUNBUFFERED": "1",
                  "RUNG_BACKEND_INTERNAL_URL": f"http://127.0.0.1:{port}",
                  "RUNG_IDENTITY_LOCAL_OCR_ENABLED": "false"})
    return backend, agent


def main():
    try:
        backend_env, agent_env = prepare_environment(os.environ)
    except ValueError as error:
        print(f"Configuration error: {error}", file=sys.stderr, flush=True)
        return 1
    children = []
    stopping = False

    def stop(_signal, _frame):
        nonlocal stopping
        stopping = True
        for child in children:
            if child.poll() is None:
                child.terminate()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    try:
        children.append(subprocess.Popen(["/opt/venv/bin/python", "-m", "uvicorn", "arbitration.api:app",
                                          "--host", "127.0.0.1", "--port", "8091", "--workers", "1"], env=agent_env))
        children.append(subprocess.Popen(["java", "-XX:MaxRAMPercentage=45", "-XX:MaxMetaspaceSize=128m",
                                          "-jar", "/app/backend.jar"], env=backend_env))
        while not stopping:
            if any(child.poll() is not None for child in children):
                print("A service exited; stopping the container for restart.", file=sys.stderr, flush=True)
                return 1
            time.sleep(0.5)
        return 0
    finally:
        for child in children:
            if child.poll() is None:
                child.terminate()
        deadline = time.monotonic() + 20
        for child in children:
            try:
                child.wait(timeout=max(0.1, deadline - time.monotonic()))
            except subprocess.TimeoutExpired:
                child.kill()
                child.wait()


if __name__ == "__main__":
    sys.exit(main())
