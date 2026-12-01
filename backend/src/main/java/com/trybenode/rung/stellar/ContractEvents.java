package com.trybenode.rung.stellar;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.Network;
import org.stellar.sdk.SorobanServer;
import org.stellar.sdk.StrKey;
import org.stellar.sdk.requests.sorobanrpc.EventFilterType;
import org.stellar.sdk.requests.sorobanrpc.GetEventsRequest;
import org.stellar.sdk.scval.Scv;

/** Read-only discovery; RPC retention and cursor pagination do not prove historical completeness. */
@Service
public class ContractEvents {
    public record Event(String id,long ledger,String closedAt,String transactionHash,String name,Long jobId,List<String> topics,String value) {}
    public record Page(List<Event> events,String cursor,long latestLedger,long oldestLedger,int rawCount) {}
    public record Bounds(long oldestLedger,long latestLedger) {}
    private final String rpcUrl,contractId;
    public ContractEvents(@Value("${rung.stellar.rpc-url:}") String rpcUrl,@Value("${rung.stellar.contract-id:}") String contractId) { this.rpcUrl=rpcUrl; this.contractId=contractId; }
    public Bounds bounds() {
        if (rpcUrl.isBlank() || !StrKey.isValidContract(contractId)) throw unavailable();
        try (SorobanServer server=new SorobanServer(rpcUrl)) {
            if (!Network.TESTNET.getNetworkPassphrase().equals(server.getNetwork().getPassphrase())) throw unavailable();
            var health=server.getHealth();
            if (health.getOldestLedger()==null || health.getLatestLedger()==null) throw unavailable();
            return new Bounds(health.getOldestLedger(),health.getLatestLedger());
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    public Page list(Long startLedger,String cursor) {
        if ((startLedger==null)==(cursor==null) || (startLedger!=null && startLedger<1) || (cursor!=null && (cursor.isBlank() || cursor.length()>256)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a start ledger or cursor");
        if (rpcUrl.isBlank() || !StrKey.isValidContract(contractId)) throw unavailable();
        try (SorobanServer server=new SorobanServer(rpcUrl)) {
            if (!Network.TESTNET.getNetworkPassphrase().equals(server.getNetwork().getPassphrase())) throw unavailable();
            var filter=GetEventsRequest.EventFilter.builder().type(EventFilterType.CONTRACT).contractIds(List.of(contractId)).build();
            var page=GetEventsRequest.PaginationOptions.builder().limit(100L).cursor(cursor).build();
            var request=GetEventsRequest.builder().startLedger(startLedger).filter(filter).pagination(page).build();
            var response=server.getEvents(request);
            if (response.getEvents()==null || response.getLatestLedger()==null || response.getOldestLedger()==null) throw unavailable();
            // Older RPC responses omit inSuccessfulContractCall. Verify their transactions
            // instead of silently dropping valid events or assuming success.
            var events=response.getEvents().stream().filter(e->{
                if (Boolean.FALSE.equals(e.getInSuccessfulContractCall())) return false;
                if (Boolean.TRUE.equals(e.getInSuccessfulContractCall())) return true;
                if (e.getTransactionHash()==null) throw unavailable();
                var state=server.getTransaction(e.getTransactionHash()).getStatus();
                if (state==org.stellar.sdk.responses.sorobanrpc.GetTransactionResponse.GetTransactionStatus.NOT_FOUND) throw unavailable();
                return state==org.stellar.sdk.responses.sorobanrpc.GetTransactionResponse.GetTransactionStatus.SUCCESS;
            }).map(e->{
                String name=null; Long job=null;
                try { var topics=e.parseTopic(); if (!topics.isEmpty()) name=Scv.fromSymbol(topics.get(0)); if (topics.size()>1) job=Scv.fromUint32(topics.get(1)); }
                catch (RuntimeException ignored) { /* Preserve unknown events as XDR. */ }
                return new Event(e.getId(),e.getLedger(),e.getLedgerClosedAt(),e.getTransactionHash(),name,job,e.getTopic(),e.getValue());
            }).toList();
            return new Page(events,response.getCursor(),response.getLatestLedger(),response.getOldestLedger(),response.getEvents().size());
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Contract event discovery unavailable"); }
}
