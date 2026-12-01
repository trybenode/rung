package com.trybenode.rung.settlement;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.AbstractTransaction;
import org.stellar.sdk.KeyPair;
import org.stellar.sdk.Network;
import org.stellar.sdk.SorobanServer;
import org.stellar.sdk.StrKey;
import org.stellar.sdk.Transaction;
import org.stellar.sdk.TransactionBuilder;
import org.stellar.sdk.operations.InvokeHostFunctionOperation;
import org.stellar.sdk.scval.Scv;
import org.stellar.sdk.xdr.SCVal;

/** Testnet-only signer. This component is never injected into the AI. */
@Component
public class SorobanSettlementGateway implements SettlementGateway {
    private final String rpcUrl, contractId, secret;
    private final boolean enabled;
    public SorobanSettlementGateway(@Value("${rung.stellar.rpc-url:}") String rpcUrl,
            @Value("${rung.stellar.contract-id:}") String contractId,
            @Value("${rung.stellar.arbiter-secret:}") String secret,
            @Value("${rung.settlement.enabled:false}") boolean enabled) {
        this.rpcUrl = rpcUrl; this.contractId = contractId; this.secret = secret; this.enabled = enabled;
    }
    @Override public Prepared prepare(OnChainJobReader.Dispute dispute, Decision decision) {
        if (!enabled || rpcUrl.isBlank() || !StrKey.isValidContract(contractId) || secret.isBlank()) throw unavailable();
        try (var server = new SorobanServer(rpcUrl)) {
            checkNetwork(server);
            KeyPair signer = KeyPair.fromSecretSeed(secret);
            if (!signer.getAccountId().equals(dispute.job().arbiter())) throw unavailable();
            var ruling = encodeRuling(decision);
            byte[] rulingHash = HexFormat.of().parseHex(decision.rulingHash());
            if (rulingHash.length != 32) throw unavailable();
            var op = InvokeHostFunctionOperation.invokeContractFunctionOperationBuilder(contractId, "resolve_dispute",
                    List.of(Scv.toUint32(dispute.jobId()), Scv.toUint32(dispute.index()), ruling, Scv.toBytes(rulingHash), Scv.toUint32(dispute.evidenceVersion()))).build();
            var tx = new TransactionBuilder(server.getAccount(signer.getAccountId()), Network.TESTNET).setBaseFee(100).setTimeout(120).addOperation(op).build();
            Transaction prepared = server.prepareTransaction(tx);
            prepared.sign(signer);
            return new Prepared(prepared.hashHex(), prepared.toEnvelopeXdrBase64());
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    static SCVal encodeRuling(Decision decision) {
        List<SCVal> values = new ArrayList<>();
        switch (decision.ruling()) {
            case "ToFreelancer", "ToClient" -> {
                if (decision.splitBpsToFreelancer() != null) throw new IllegalArgumentException("Unexpected split");
                values.add(Scv.toSymbol(decision.ruling()));
            }
            case "Split" -> {
                Integer split = decision.splitBpsToFreelancer();
                if (split == null || split < 1 || split > 9999) throw new IllegalArgumentException("Invalid split");
                values.add(Scv.toSymbol("Split")); values.add(Scv.toUint32(split));
            }
            default -> throw new IllegalArgumentException("Invalid ruling");
        }
        return Scv.toVec(values);
    }
    @Override public void submit(Prepared prepared) {
        if (!enabled || rpcUrl.isBlank()) throw unavailable();
        try (var server = new SorobanServer(rpcUrl)) {
            checkNetwork(server);
            AbstractTransaction parsed = AbstractTransaction.fromEnvelopeXdr(prepared.signedEnvelope(), Network.TESTNET);
            if (!(parsed instanceof Transaction tx) || !tx.hashHex().equals(prepared.transactionHash())) throw unavailable();
            var result = server.sendTransaction(tx);
            if (result.getHash() != null && !result.getHash().equals(prepared.transactionHash())) throw unavailable();
            switch (result.getStatus()) {
                case PENDING, DUPLICATE -> { return; }
                default -> throw unavailable();
            }
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    @Override public ChainState status(String hash) {
        if (!enabled || rpcUrl.isBlank()) throw unavailable();
        try (var server = new SorobanServer(rpcUrl)) {
            checkNetwork(server);
            var result = server.getTransaction(hash);
            if (result.getTxHash() != null && !hash.equals(result.getTxHash())) throw unavailable();
            return switch (result.getStatus()) {
                case SUCCESS -> ChainState.SUCCESS;
                case FAILED -> ChainState.FAILED;
                case NOT_FOUND -> ChainState.NOT_FOUND;
            };
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    @Override public long expiredAfterLedger(Prepared prepared) {
        if (!enabled || rpcUrl.isBlank()) throw unavailable();
        try (var server=new SorobanServer(rpcUrl)) {
            checkNetwork(server);
            AbstractTransaction parsed=AbstractTransaction.fromEnvelopeXdr(prepared.signedEnvelope(),Network.TESTNET);
            if (!(parsed instanceof Transaction tx) || !tx.hashHex().equals(prepared.transactionHash()) || tx.getTimeBounds()==null) throw unavailable();
            var max=tx.getTimeBounds().getMaxTime();
            if (max==null || max.signum()<=0) throw unavailable();
            var ledger=server.getLatestLedger();
            if (ledger.getCloseTime()==null || ledger.getSequence()==null || max.compareTo(java.math.BigInteger.valueOf(ledger.getCloseTime()))>=0) return -1;
            if (server.getTransaction(prepared.transactionHash()).getStatus()!=org.stellar.sdk.responses.sorobanrpc.GetTransactionResponse.GetTransactionStatus.NOT_FOUND) return -1;
            return Integer.toUnsignedLong(ledger.getSequence());
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    private static void checkNetwork(SorobanServer server) {
        if (!Network.TESTNET.getNetworkPassphrase().equals(server.getNetwork().getPassphrase())) throw unavailable();
    }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Testnet settlement service unavailable"); }
}
