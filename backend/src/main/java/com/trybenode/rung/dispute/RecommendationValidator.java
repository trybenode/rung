package com.trybenode.rung.dispute;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Validate untrusted model output against the evidence selected by the authorized caller. */
@Component
public class RecommendationValidator {
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final int MAX_REASONING = 4000;
    private static final int MAX_ITEMS = 100;
    private static final int MAX_FLAG = 500;

    public ArbitrationRecommendation validate(ArbitrationRecommendation result, Set<String> authorizedEvidence) {
        if (result == null || authorizedEvidence == null) throw invalid();
        String ruling = result.recommendation();
        if (ruling == null || !List.of("toFreelancer", "toClient", "split").contains(ruling)) throw invalid();
        Integer split = result.splitBpsToFreelancer();
        if ("split".equals(ruling)) {
            if (split == null || split < 1 || split > 9999) throw invalid();
        } else if (split != null) throw invalid();
        if (result.reasoning() == null || result.reasoning().isBlank() || result.reasoning().length() > MAX_REASONING) throw invalid();
        if (result.confidence() == null || !Double.isFinite(result.confidence()) || result.confidence() < 0 || result.confidence() > 1) throw invalid();
        if (result.citedEvidence() == null || result.citedEvidence().size() > MAX_ITEMS || result.flags() == null || result.flags().size() > MAX_ITEMS) throw invalid();
        for (String hash : result.citedEvidence()) {
            if (hash == null || !SHA256.matcher(hash).matches() || !authorizedEvidence.contains(hash)) throw invalid();
        }
        for (String flag : result.flags()) {
            if (flag == null || flag.isBlank() || flag.length() > MAX_FLAG) throw invalid();
        }
        return new ArbitrationRecommendation(ruling, split, result.reasoning(), List.copyOf(result.citedEvidence()), result.confidence(), List.copyOf(result.flags()));
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid arbitration recommendation"); }
}
