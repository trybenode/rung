# Rung agent

The Python service runs separately from the Java backend. It receives a short-lived,
RSA-signed token for each investigation. The backend supplies a manifest, and the
agent can read only evidence hashes in that manifest through a run-scoped callback.
It produces a recommendation; it has no settlement key or ruling authority.
The provider loop has request, evidence-read, time, response-size and cost bounds.
It uses Groq's OpenAI-compatible chat-completions API. Set `GROQ_API_KEY`,
`GROQ_MODEL` (an ID currently available to your Groq account), and the model's
published prices in `agent/.env.example` before use.

From the repository root, create a virtual environment and install
`agent/requirements.txt`, copy `agent/.env.example` to `agent/.env`, set its
variables, then run:

```sh
set -a
source agent/.env
set +a
PYTHONPATH=agent uvicorn arbitration.api:app --host 127.0.0.1 --port 8091 --workers 1
PYTHONPATH=agent python -m unittest discover -s agent/tests -v
```

The provider tests use `httpx.MockTransport`; they do not contact Groq and need
no API key. To exercise a real request, configure the agent environment and
backend agent-token keys, start the backend and agent, log in with an authorized
arbiter wallet, open a testnet dispute, and choose **Run agent**. Confirm that the
recommendation contains `reasoning` and citations for inspected evidence. The
agent only advises; a human reviewer must still record and submit the decision.

If an analysis returns 502, check the agent and backend logs for the run ID,
failure stage, exception type, and upstream HTTP status. These diagnostics do not
include evidence, provider responses, or credentials. Both processes need to be
restarted after changing their configuration.

`RUNG_AGENT_PUBLIC_KEY_B64` is Base64 DER SubjectPublicKeyInfo corresponding to
the backend's separate PKCS#8 private key. Never put the backend's private key or
Stellar signing key in this process. For non-loopback connections use HTTPS and
restrict service access at the network layer. Run one worker: the identity replay
cache is process-local.

## Identity comparison

Identity processing is off by default. The local PDF/image extractor and Tesseract
OCR return match flags only; they do not establish document authenticity, liveness,
or issuer validity. A human reviewer must decide. Synthetic tests can use
`RUNG_IDENTITY_SYNTHETIC_ONLY=true`; never use that setting for real documents.
The code does not itself enforce network isolation. Before real documents are enabled,
operators must implement and review a network-isolated, resource-limited worker,
approve the privacy and retention policy, and configure the backend and agent gates.
On hosts without the required memory limit, real processing fails closed.
