package com.trybenode.rung.stellar;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.StrKey;
import org.stellar.sdk.scval.Scv;
import org.stellar.sdk.xdr.SCVal;

/** Stores confirmed events and a cursor atomically; a retention gap never becomes complete coverage. */
@Service
public class ContractEventIndex {
    public record Status(String state,long deploymentLedger,long nextLedger,Long coveredThrough) {}
    private record Cursor(long deployment,long next,String cursor,Long cursorLedger,String state) {}
    record Decoded(Integer index,String ruling) {}
    private final JdbcTemplate jdbc;
    private final ContractEvents source;
    private final String contract;
    private final long start;
    public ContractEventIndex(JdbcTemplate jdbc,ContractEvents source,@Value("${rung.stellar.contract-id:}") String contract,
                              @Value("${rung.stellar.deployment-ledger:0}") long start) {
        this.jdbc=jdbc; this.source=source; this.contract=contract; this.start=start;
    }
    @Transactional
    public Status sync() {
        if (!StrKey.isValidContract(contract) || start<1) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Event index is not configured");
        jdbc.update("INSERT INTO contract_event_index_state(contract_id,deployment_ledger,next_ledger,state) VALUES (?,?,?,'CATCHING_UP') ON CONFLICT DO NOTHING",contract,start,start);
        Cursor c=jdbc.queryForObject("SELECT deployment_ledger,next_ledger,cursor,cursor_ledger,state FROM contract_event_index_state WHERE contract_id=? FOR UPDATE",
                (rs,n)->new Cursor(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getObject(4,Long.class),rs.getString(5)),contract);
        if (c==null || c.deployment()!=start) throw new ResponseStatusException(HttpStatus.CONFLICT,"Event index configuration changed");
        if ("GAP".equals(c.state())) return status();
        var bounds=source.bounds();
        long resume=c.cursor()!=null && c.cursorLedger()!=null?c.cursorLedger():c.next();
        if (resume<bounds.oldestLedger()) {
            jdbc.update("UPDATE contract_event_index_state SET state='GAP',updated_at=now() WHERE contract_id=?",contract);
            return status();
        }
        if (resume>bounds.latestLedger()) return status();
        var page=source.list(c.cursor()==null?c.next():null,c.cursor());
        for (var event:page.events()) save(event);
        boolean more=page.rawCount()>=100;
        if (more && (page.cursor()==null || page.cursor().isBlank() || page.events().isEmpty()))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Event cursor is unavailable");
        if (more) {
            long last=page.events().get(page.events().size()-1).ledger();
            jdbc.update("UPDATE contract_event_index_state SET cursor=?,cursor_ledger=?,state='CATCHING_UP',updated_at=now() WHERE contract_id=?",page.cursor(),last,contract);
        } else {
            // Revisit the latest closed ledger next time; unique event IDs deduplicate it.
            jdbc.update("UPDATE contract_event_index_state SET next_ledger=?,covered_through=?,cursor=NULL,cursor_ledger=NULL,state='CURRENT',updated_at=now() WHERE contract_id=?",page.latestLedger(),page.latestLedger(),contract);
        }
        return status();
    }
    public Status status() {
        var rows=jdbc.query("SELECT state,deployment_ledger,next_ledger,covered_through FROM contract_event_index_state WHERE contract_id=?",(rs,n)->new Status(rs.getString(1),rs.getLong(2),rs.getLong(3),rs.getObject(4,Long.class)),contract);
        return rows.isEmpty()?new Status("UNINITIALIZED",start,start,null):rows.get(0);
    }
    private void save(ContractEvents.Event e) {
        if (e.id()==null || e.name()==null || e.jobId()==null || e.transactionHash()==null || !e.transactionHash().matches("[0-9a-fA-F]{64}"))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Unsupported contract event");
        try {
            var decoded=decode(e.name(),e.value());
            OffsetDateTime closed=OffsetDateTime.parse(e.closedAt());
            int inserted=jdbc.update("INSERT INTO contract_events(contract_id,event_id,ledger,closed_at,transaction_hash,event_name,job_id,milestone_index,ruling,value_xdr) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                    contract,e.id(),e.ledger(),closed,e.transactionHash(),e.name(),e.jobId(),decoded.index(),decoded.ruling(),e.value());
            if (inserted==0) {
                Boolean same=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM contract_events WHERE contract_id=? AND event_id=? AND ledger=? AND closed_at=? AND transaction_hash=? AND event_name=? AND job_id=? AND milestone_index IS NOT DISTINCT FROM ? AND ruling IS NOT DISTINCT FROM ? AND value_xdr=?)",Boolean.class,
                        contract,e.id(),e.ledger(),closed,e.transactionHash(),e.name(),e.jobId(),decoded.index(),decoded.ruling(),e.value());
                if (!Boolean.TRUE.equals(same)) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Conflicting event data");
            }
        } catch (DateTimeParseException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Invalid event timestamp"); }
    }
    static Decoded decode(String name,String encoded) {
        try {
            var fields=Scv.fromMap(SCVal.fromXdrBase64(encoded));
            Integer index=null; String ruling=null;
            SCVal rawIndex=fields.get(Scv.toSymbol("index"));
            if (rawIndex!=null) index=Math.toIntExact(Scv.fromUint32(rawIndex));
            SCVal rawRuling=fields.get(Scv.toSymbol("ruling"));
            if (rawRuling!=null) {
                var parts=new ArrayList<>(Scv.fromVec(rawRuling));
                if (parts.isEmpty()) throw new IllegalArgumentException();
                ruling=Scv.fromSymbol(parts.get(0));
            }
            if (java.util.Set.of("milestone_submitted","milestone_released","auto_released","dispute_raised","evidence_added","dispute_resolved","arbiter_timed_out").contains(name) && index==null) throw new IllegalArgumentException();
            return new Decoded(index,ruling);
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Unsupported contract event data"); }
    }
}
