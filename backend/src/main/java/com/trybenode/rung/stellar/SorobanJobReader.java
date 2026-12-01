package com.trybenode.rung.stellar;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.Network;
import org.stellar.sdk.SorobanServer;
import org.stellar.sdk.StrKey;
import org.stellar.sdk.TransactionBuilder;
import org.stellar.sdk.operations.InvokeHostFunctionOperation;
import org.stellar.sdk.scval.Scv;
import org.stellar.sdk.xdr.SCVal;

@Component
public class SorobanJobReader implements OnChainJobReader {
    private final String rpcUrl, contractId, source;
    public SorobanJobReader(@Value("${rung.stellar.rpc-url:}") String rpcUrl,
                            @Value("${rung.stellar.contract-id:}") String contractId,
                            @Value("${rung.stellar.read-source:}") String source) {
        this.rpcUrl = rpcUrl; this.contractId = contractId; this.source = source;
    }
    @Override public long latestLedgerTime() {
        try (SorobanServer server=connect()) {
            var ledger=server.getLatestLedger();
            if (ledger.getCloseTime()==null || ledger.getCloseTime()<0) throw unavailable();
            return ledger.getCloseTime();
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    @Override public Job getJob(long id) {
        validateId(id);
        try (SorobanServer server = connect()) { return decodeJob(simulate(server, "get_job", List.of(Scv.toUint32(id)))); }
        catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    @Override public JobView getJobView(long id) {
        validateId(id);
        try (SorobanServer server=connect()) {
            return decodeJobView(id,simulate(server,"get_job",List.of(Scv.toUint32(id))));
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    static JobView decodeJobView(long id,SCVal raw) {
            Job parties=decodeJob(raw);
            var milestones=new ArrayList<MilestoneView>();
            for (SCVal m:Scv.fromVec(field(raw,"milestones"))) {
                milestones.add(new MilestoneView(Scv.fromInt128(field(m,"amount")).toString(),
                        enumName(field(m,"status")),hash(field(m,"evidence")),
                        Scv.fromUint64(field(m,"submitted_at")).longValueExact()));
            }
            return new JobView(id,parties.client(),parties.freelancer(),parties.arbiter(),
                    Scv.fromAddress(field(raw,"token")).getEncodedAddress(),Scv.fromInt128(field(raw,"total")).toString(),
                    enumName(field(raw,"status")),decodeTerms(raw),List.copyOf(milestones),
                    Scv.fromUint64(field(raw,"last_activity")).longValueExact());
    }
    private static String enumName(SCVal value) {
        var parts=new ArrayList<>(Scv.fromVec(value));
        if (parts.size()!=1) throw new IllegalArgumentException("Invalid contract status");
        return Scv.fromSymbol(parts.get(0));
    }
    @Override public Dispute getDispute(long id, int index) { return getDisputeAtLeast(id,index,0); }
    @Override public Dispute getDisputeAtLeast(long id, int index, long minimumLedger) {
        validateId(id);
        if (minimumLedger < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid minimum ledger");
        if (index < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid milestone index");
        try (SorobanServer server = connect()) {
            SCVal rawJob = simulate(server, "get_job", List.of(Scv.toUint32(id)), minimumLedger);
            var job = decodeJob(rawJob);
            List<SCVal> milestones = new ArrayList<>(Scv.fromVec(field(rawJob, "milestones")));
            if (index >= milestones.size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid milestone index");
            SCVal milestone = milestones.get(index);
            List<SCVal> status = new ArrayList<>(Scv.fromVec(field(milestone, "status")));
            if (status.size() != 1 || !"Disputed".equals(Scv.fromSymbol(status.get(0))))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Milestone is not disputed on chain");
            SCVal dispute = simulate(server, "get_dispute", List.of(Scv.toUint32(id), Scv.toUint32(index)), minimumLedger);
            return decodeDispute(job, id, index, milestone, dispute, decodeTerms(rawJob),
                    Scv.fromAddress(field(rawJob, "token")).getEncodedAddress());
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    private SorobanServer connect() {
        if (rpcUrl.isBlank() || !StrKey.isValidContract(contractId) || !StrKey.isValidEd25519PublicKey(source)) throw unavailable();
        SorobanServer server = new SorobanServer(rpcUrl);
        try {
            if (!Network.TESTNET.getNetworkPassphrase().equals(server.getNetwork().getPassphrase())) throw unavailable();
            return server;
        } catch (Exception e) {
            try { server.close(); } catch (Exception ignored) { }
            throw unavailable();
        }
    }
    private SCVal simulate(SorobanServer server, String method, List<SCVal> args) { return simulate(server,method,args,0); }
    private SCVal simulate(SorobanServer server, String method, List<SCVal> args, long minimumLedger) {
        var op = InvokeHostFunctionOperation.invokeContractFunctionOperationBuilder(contractId, method, args).build();
        var tx = new TransactionBuilder(server.getAccount(source), Network.TESTNET).setBaseFee(100).setTimeout(30).addOperation(op).build();
        var result = server.simulateTransaction(tx);
        if (result.getError() != null || result.getResults() == null || result.getResults().size() != 1
                || result.getLatestLedger() == null || result.getLatestLedger() < minimumLedger) throw unavailable();
        return result.getResults().get(0).parseXdr();
    }
    static Job decodeJob(SCVal value) {
        String client = Scv.fromAddress(field(value, "client")).getEncodedAddress();
        String freelancer = Scv.fromAddress(field(value, "freelancer")).getEncodedAddress();
        String arbiter = Scv.fromAddress(field(value, "arbiter")).getEncodedAddress();
        int count = Scv.fromVec(field(value, "milestones")).size();
        return new Job(client, freelancer, arbiter, count);
    }
    static Dispute decodeDispute(Job job, long id, int index, SCVal milestone, SCVal dispute, Terms terms, String token) {
        return new Dispute(job, id, index, Scv.fromInt128(field(milestone, "amount")).toString(),
                hash(field(milestone, "evidence")), Scv.fromUint64(field(milestone, "submitted_at")).longValueExact(),
                Scv.fromUint64(field(dispute, "raised_at")).longValueExact(),
                hashes(field(dispute, "client_evidence")), hashes(field(dispute, "freelancer_evidence")),
                Scv.fromUint32(field(dispute, "evidence_version")), terms, token);
    }
    private static Terms decodeTerms(SCVal rawJob) {
        SCVal terms = field(rawJob, "terms");
        return new Terms(Scv.fromUint64(field(terms, "review_window")).toString(),
                Scv.fromUint64(field(terms, "dispute_window")).toString(),
                Scv.fromUint64(field(terms, "arbiter_window")).toString(),
                Scv.fromUint64(field(terms, "inactivity_window")).toString(),
                Scv.fromInt128(field(terms, "arbiter_fee")).toString());
    }
    private static List<String> hashes(SCVal val) {
        var values = Scv.fromVec(val);
        if (values.size() > 10) throw new IllegalArgumentException("Too many on-chain evidence entries");
        return values.stream().map(SorobanJobReader::hash).toList();
    }
    private static String hash(SCVal val) {
        byte[] bytes = Scv.fromBytes(val);
        if (bytes.length != 32) throw new IllegalArgumentException("Invalid hash");
        return HexFormat.of().formatHex(bytes);
    }
    private static SCVal field(SCVal val, String key) {
        Map<SCVal, SCVal> map = Scv.fromMap(val);
        SCVal found = map.get(Scv.toSymbol(key));
        if (found == null) throw new IllegalArgumentException("Missing contract field");
        return found;
    }
    private static void validateId(long id) {
        if (id < 0 || id > 0xffffffffL) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid job ID");
    }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Testnet contract state unavailable"); }
}
