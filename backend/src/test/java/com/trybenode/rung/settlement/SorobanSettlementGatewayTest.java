package com.trybenode.rung.settlement;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.stellar.sdk.scval.Scv;
import static org.junit.jupiter.api.Assertions.*;

class SorobanSettlementGatewayTest {
    @Test void encodesContractRulingVariants() {
        var split = new ArrayList<>(Scv.fromVec(SorobanSettlementGateway.encodeRuling(new SettlementGateway.Decision("Split",6000,"a".repeat(64)))));
        assertEquals("Split", Scv.fromSymbol(split.get(0)));
        assertEquals(6000, Scv.fromUint32(split.get(1)));
        var client = new ArrayList<>(Scv.fromVec(SorobanSettlementGateway.encodeRuling(new SettlementGateway.Decision("ToClient",null,"a".repeat(64)))));
        assertEquals(1,client.size()); assertEquals("ToClient",Scv.fromSymbol(client.get(0)));
    }
    @Test void rejectsInvalidRulingsWithoutCallingNetwork() {
        assertThrows(IllegalArgumentException.class, () -> SorobanSettlementGateway.encodeRuling(new SettlementGateway.Decision("Split",10000,"a".repeat(64))));
        assertThrows(IllegalArgumentException.class, () -> SorobanSettlementGateway.encodeRuling(new SettlementGateway.Decision("ToClient",1,"a".repeat(64))));
        assertThrows(IllegalArgumentException.class, () -> SorobanSettlementGateway.encodeRuling(new SettlementGateway.Decision("PayOther",null,"a".repeat(64))));
    }
}
