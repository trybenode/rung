package com.trybenode.rung.dispute;

import com.google.gson.Gson;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class DisputeFingerprint {
    private static final Gson GSON = new Gson();
    static String of(OnChainJobReader.Dispute dispute) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(GSON.toJson(dispute).getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
