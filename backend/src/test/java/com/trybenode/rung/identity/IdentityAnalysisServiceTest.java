package com.trybenode.rung.identity;

import com.google.gson.JsonParser;
import com.trybenode.rung.agent.PythonAgentClient;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class IdentityAnalysisServiceTest {
    @Test void comparisonIsAdvisoryAndInvalidResultsAreNotStored() {
        var gate=mock(IdentityGate.class); var store=mock(IdentityCaseStore.class);
        var crypto=mock(IdentityCrypto.class); var agent=mock(PythonAgentClient.class);
        UUID id=UUID.randomUUID(); UUID lease=UUID.randomUUID();
        var claim=new IdentityCaseStore.Claimed(id,"wallet","application/pdf",new byte[]{1},new byte[]{2},new byte[]{3},lease);
        when(store.claim(id,"wallet")).thenReturn(claim);
        when(crypto.decrypt(any(),eq("profile:wallet"))).thenReturn("{\"fullName\":\"Synthetic Person\",\"dateOfBirth\":\"1990-01-01\"}".getBytes(StandardCharsets.UTF_8));
        when(crypto.decrypt(any(),eq("identity-number:"+id))).thenReturn("TEST1234".getBytes(StandardCharsets.UTF_8));
        when(crypto.decrypt(any(),eq("identity-document:"+id))).thenReturn(new byte[]{1,2,3});
        when(agent.compareIdentity(anyString(),any())).thenReturn(JsonParser.parseString("{\"nameMatch\":true,\"dateOfBirthMatch\":true,\"documentNumberMatch\":true,\"assurance\":\"document_match_only\",\"humanReviewRequired\":false}").getAsJsonObject());
        var service=new IdentityAnalysisService(gate,store,crypto,agent);
        assertThrows(ResponseStatusException.class,()->service.compare(id,"wallet"));
        verify(store,never()).complete(any(),anyString()); verify(store).fail(claim);
        when(agent.compareIdentity(anyString(),any())).thenReturn(JsonParser.parseString("{\"nameMatch\":true,\"dateOfBirthMatch\":true,\"documentNumberMatch\":true,\"assurance\":\"document_match_only\",\"humanReviewRequired\":true}").getAsJsonObject());
        service.compare(id,"wallet"); verify(store).complete(eq(claim),contains("document_match_only"));
    }
    @Test void gateDefaultsClosedUntilAllControlsAreConfigured() {
        assertThrows(ResponseStatusException.class,()->new IdentityGate(false,false,false,"").requireEnabled());
        assertThrows(ResponseStatusException.class,()->new IdentityGate(true,true,false,"v1").requireEnabled());
        assertDoesNotThrow(()->new IdentityGate(true,true,true,"v1").requireEnabled());
    }
}
