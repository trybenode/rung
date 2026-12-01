package com.trybenode.rung.stellar;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.stellar.sdk.scval.Scv;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ContractEventIndexTest {
    @Test void decodesMilestoneAndRulingFromContractEvent() throws Exception {
        var value=Scv.toMap(Map.of(Scv.toSymbol("index"),Scv.toUint32(3),
                Scv.toSymbol("ruling"),Scv.toVec(List.of(Scv.toSymbol("ToFreelancer"))))).toXdrBase64();
        var result=ContractEventIndex.decode("dispute_resolved",value);
        assertEquals(3,result.index()); assertEquals("ToFreelancer",result.ruling());
    }
    @Test void refusesARequiredMissingMilestone() throws Exception {
        var value=Scv.toMap(Map.of()).toXdrBase64();
        assertThrows(ResponseStatusException.class,()->ContractEventIndex.decode("dispute_raised",value));
    }
}
