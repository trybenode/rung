package com.trybenode.rung.stellar;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.KeyPair;
import org.stellar.sdk.scval.Scv;
import static org.junit.jupiter.api.Assertions.*;

class SorobanJobReaderTest {
    @Test
    void decodesContractJobFields() {
        String client = KeyPair.random().getAccountId();
        String worker = KeyPair.random().getAccountId();
        String arbiter = KeyPair.random().getAccountId();
        var value = Scv.toMap(Map.of(Scv.toSymbol("client"), Scv.toAddress(client),
                Scv.toSymbol("freelancer"), Scv.toAddress(worker), Scv.toSymbol("arbiter"), Scv.toAddress(arbiter),
                Scv.toSymbol("milestones"), Scv.toVec(List.of(Scv.toVoid(), Scv.toVoid()))));
        assertEquals(new OnChainJobReader.Job(client, worker, arbiter, 2), SorobanJobReader.decodeJob(value));
    }

    @Test
    void missingConfigurationFailsClosed() {
        var reader = new SorobanJobReader("", "", "");
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> reader.getJob(1)).getStatusCode().value());
    }

    @Test
    void decodesDisputeHashesAndAmounts() {
        var job = new OnChainJobReader.Job("client", "worker", "arbiter", 1);
        byte[] hash = new byte[32];
        java.util.Arrays.fill(hash, (byte) 0xab);
        var milestone = Scv.toMap(Map.of(Scv.toSymbol("amount"), Scv.toInt128(java.math.BigInteger.valueOf(123)),
                Scv.toSymbol("evidence"), Scv.toBytes(hash), Scv.toSymbol("submitted_at"),
                Scv.toUint64(java.math.BigInteger.valueOf(9))));
        var dispute = Scv.toMap(Map.of(Scv.toSymbol("raised_at"), Scv.toUint64(java.math.BigInteger.TEN),
                Scv.toSymbol("client_evidence"), Scv.toVec(List.of(Scv.toBytes(hash))),
                Scv.toSymbol("freelancer_evidence"), Scv.toVec(List.of()),
                Scv.toSymbol("evidence_version"), Scv.toUint32(2)));
        var terms = new OnChainJobReader.Terms("1", "2", "3", "4", "0");
        var decoded = SorobanJobReader.decodeDispute(job, 4, 0, milestone, dispute, terms, "token");
        assertEquals("123", decoded.amount());
        assertEquals("ab".repeat(32), decoded.submissionHash());
        assertEquals(List.of("ab".repeat(32)), decoded.clientEvidence());
        assertEquals(2, decoded.evidenceVersion());
    }

}
