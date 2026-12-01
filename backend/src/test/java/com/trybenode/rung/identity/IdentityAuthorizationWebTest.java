package com.trybenode.rung.identity;

import com.trybenode.rung.config.SecurityConfiguration;
import com.trybenode.rung.config.CorsConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({IdentityReviewController.class,IdentityHoldController.class})
@Import({SecurityConfiguration.class,CorsConfig.class})
class IdentityAuthorizationWebTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean IdentityReviewerService reviews;
    @Test void queueRequiresDedicatedReviewerScope() throws Exception {
        mvc.perform(get("/identity/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/identity/reviews").with(jwt().authorities(()->"SCOPE_rung.user"))).andExpect(status().isForbidden());
        mvc.perform(get("/identity/reviews").with(jwt().authorities(()->"SCOPE_rung.arbiter"))).andExpect(status().isForbidden());
        mvc.perform(get("/identity/reviews").with(jwt().authorities(()->"SCOPE_rung.identity_review"))).andExpect(status().isOk());
    }
    @Test void legalHoldRequiresAdminScope() throws Exception {
        String path="/admin/identity/cases/00000000-0000-0000-0000-000000000001/hold";
        mvc.perform(put(path).with(jwt().authorities(()->"SCOPE_rung.identity_review")).contentType("application/json").content("{\"hold\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(jwt().authorities(()->"SCOPE_rung.admin")).contentType("application/json").content("{\"hold\":true}"))
                .andExpect(status().isNoContent());
    }
}
