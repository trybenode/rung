package com.trybenode.rung.arbitration;

import com.google.gson.*;
import com.trybenode.rung.dispute.ArbitrationRecommendation;
import com.trybenode.rung.dispute.RecommendationValidator;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** The backend deterministically validates the isolated agent's untrusted output. */
@Service
public class ArbitrationEngine {
    private static final int MAX_INPUT_BYTES = 24000;
    private static final Set<String> KEYS = Set.of("recommendation", "splitBpsToFreelancer", "reasoning", "citedEvidence", "confidence", "flags");
    private final ArbitrationModel model;
    private final RecommendationValidator validator;
    public ArbitrationEngine(ArbitrationModel model, RecommendationValidator validator) { this.model = model; this.validator = validator; }
    public ArbitrationRecommendation analyze(JsonObject context, Set<String> authorizedHashes, List<String> systemFlags, UUID runId) {
        String input = context.toString();
        if (input.getBytes(StandardCharsets.UTF_8).length > MAX_INPUT_BYTES)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Dispute context exceeds the AI input limit");
        String answer = model.recommend(input, runId);
        try {
            JsonObject obj = JsonParser.parseString(answer).getAsJsonObject();
            if (!obj.keySet().equals(KEYS)) throw new IllegalArgumentException();
            String recommendation = string(obj.get("recommendation"));
            Integer split = null;
            if (!obj.get("splitBpsToFreelancer").isJsonNull()) {
                JsonElement value = obj.get("splitBpsToFreelancer");
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !value.getAsString().matches("[0-9]{1,4}")) throw new IllegalArgumentException();
                split = value.getAsInt();
            }
            JsonElement confidenceValue = obj.get("confidence");
            if (!confidenceValue.isJsonPrimitive() || !confidenceValue.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException();
            var flags = new ArrayList<>(strings(obj.get("flags")));
            flags.addAll(systemFlags);
            var result = new ArbitrationRecommendation(recommendation, split, string(obj.get("reasoning")), strings(obj.get("citedEvidence")), confidenceValue.getAsDouble(), flags);
            return validator.validate(result, authorizedHashes);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid arbitration recommendation");
        }
    }
    private static String string(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
        return element.getAsString();
    }
    private static List<String> strings(JsonElement element) {
        if (element == null || !element.isJsonArray()) throw new IllegalArgumentException();
        var result = new ArrayList<String>();
        for (var item : element.getAsJsonArray()) result.add(string(item));
        return result;
    }
}
