package com.trybenode.rung.identity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.trybenode.rung.agent.PythonAgentClient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IdentityAnalysisService {
    private final IdentityGate gate;
    private final IdentityCaseStore store;
    private final IdentityCrypto crypto;
    private final PythonAgentClient agent;
    public IdentityAnalysisService(IdentityGate gate,IdentityCaseStore store,IdentityCrypto crypto,PythonAgentClient agent) {
        this.gate=gate; this.store=store; this.crypto=crypto; this.agent=agent;
    }
    public void compare(UUID id,String wallet) {
        gate.requireEnabled();
        var claim=store.claim(id,wallet);
        try {
            JsonObject profile=JsonParser.parseString(new String(crypto.decrypt(claim.profile(),"profile:"+wallet),StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject context=new JsonObject();
            context.addProperty("document",Base64.getEncoder().encodeToString(crypto.decrypt(claim.document(),"identity-document:"+id)));
            context.addProperty("contentType",claim.contentType());
            context.add("fullName",profile.get("fullName")); context.add("dateOfBirth",profile.get("dateOfBirth"));
            context.addProperty("documentNumber",new String(crypto.decrypt(claim.number(),"identity-number:"+id),StandardCharsets.UTF_8));
            JsonObject result=agent.compareIdentity(context.toString(),UUID.randomUUID());
            if (!result.keySet().equals(Set.of("nameMatch","dateOfBirthMatch","documentNumberMatch","assurance","humanReviewRequired"))
                    || !"document_match_only".equals(result.get("assurance").getAsString())
                    || !result.get("humanReviewRequired").isJsonPrimitive() || !result.get("humanReviewRequired").getAsJsonPrimitive().isBoolean()
                    || !result.get("humanReviewRequired").getAsBoolean()) throw invalid();
            for (String field: Set.of("nameMatch","dateOfBirthMatch","documentNumberMatch"))
                if (!result.get(field).isJsonPrimitive() || !result.get(field).getAsJsonPrimitive().isBoolean()) throw invalid();
            store.complete(claim,result.toString());
        } catch (RuntimeException e) {
            store.fail(claim);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Identity comparison failed");
        }
    }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Invalid identity comparison"); }
}
