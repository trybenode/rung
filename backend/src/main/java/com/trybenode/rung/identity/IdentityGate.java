package com.trybenode.rung.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Real-document intake must remain off until operational privacy safeguards are approved. */
@Service
public class IdentityGate {
    private final boolean enabled,privacyApproved,sandboxEnforced;
    private final String policyVersion;
    public IdentityGate(@Value("${rung.identity.enabled:false}") boolean enabled,
                        @Value("${rung.identity.privacy-approved:false}") boolean privacyApproved,
                        @Value("${rung.identity.sandbox-enforced:false}") boolean sandboxEnforced,
                        @Value("${rung.identity.policy-version:}") String policyVersion) {
        this.enabled=enabled; this.privacyApproved=privacyApproved; this.sandboxEnforced=sandboxEnforced; this.policyVersion=policyVersion;
    }
    public void requireEnabled() {
        if (!enabled || !privacyApproved || !sandboxEnforced || policyVersion.isBlank())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Identity review is not enabled");
    }
}
