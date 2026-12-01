package com.trybenode.rung.settlement;

import com.trybenode.rung.stellar.OnChainJobReader;

public interface SettlementGateway {
    record Decision(String ruling, Integer splitBpsToFreelancer, String rulingHash) {}
    record Prepared(String transactionHash, String signedEnvelope) {}
    enum ChainState { SUCCESS, FAILED, NOT_FOUND }
    Prepared prepare(OnChainJobReader.Dispute dispute, Decision decision);
    void submit(Prepared prepared);
    ChainState status(String transactionHash);
    /** Ledger at which this envelope has expired, or -1 when not provably expired. */
    long expiredAfterLedger(Prepared prepared);
}
