"""Verify backend-issued, run-scoped credentials without possessing the signing key."""
import base64
import hashlib
import hmac
import os
import time

import jwt
from cryptography.hazmat.primitives.serialization import load_der_public_key


def authenticate(token: str, run_id: str, context: str, audience: str = "rung-agent") -> dict:
    """Reject forged, expired, replayed-for-another-run, or context-altered requests."""
    try:
        raw_key = base64.b64decode(os.environ["RUNG_AGENT_PUBLIC_KEY_B64"], validate=True)
        key = load_der_public_key(raw_key)
        claims = jwt.decode(token, key, algorithms=["RS256"], audience=audience,
                            issuer="rung-backend", options={"require": ["exp", "iat", "sub", "jti", "ctx"]})
        digest = hashlib.sha256(context.encode("utf-8")).hexdigest()
        if claims["sub"] != run_id or not hmac.compare_digest(claims["ctx"], digest):
            raise ValueError("scope mismatch")
        if claims["exp"] - claims["iat"] > 90 or claims["iat"] > time.time() + 5:
            raise ValueError("invalid credential lifetime")
        return claims
    except (KeyError, ValueError, TypeError, jwt.PyJWTError) as exc:
        raise PermissionError("invalid service credential") from exc
