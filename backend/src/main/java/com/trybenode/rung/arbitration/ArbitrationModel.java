package com.trybenode.rung.arbitration;

import java.util.UUID;

/** Calls a separate, run-scoped recommendation service. */
public interface ArbitrationModel {
    String recommend(String manifest, UUID runId);
}
