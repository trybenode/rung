package com.trybenode.rung.dispute;

import java.util.List;

/** A recommendation is advisory; it is never an authorization to settle a dispute. */
public record ArbitrationRecommendation(String recommendation, Integer splitBpsToFreelancer,
        String reasoning, List<String> citedEvidence, Double confidence, List<String> flags) {}
