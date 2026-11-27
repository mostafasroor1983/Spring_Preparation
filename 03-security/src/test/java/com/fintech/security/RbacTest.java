package com.fintech.security;

import com.fintech.security.p01_jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RbacTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    private String bearer(String user, String... roles) {
        return "Bearer " + jwtService.issue(user, List.of(roles));
    }

    @Test
    void publicEndpointNeedsNoToken() throws Exception {
        mvc.perform(get("/api/public/ping")).andExpect(status().isOk());
    }

    @Test
    void missingTokenIs401NotRedirect() throws Exception {
        mvc.perform(get("/api/payments")).andExpect(status().isUnauthorized());
    }

    @Test
    void garbageTokenIs401() throws Exception {
        mvc.perform(get("/api/payments").header("Authorization", "Bearer not.a.jwt")).andExpect(status().isUnauthorized());
    }

    @Test
    void tellerCanReadPaymentsButNotAdmin() throws Exception {
        mvc.perform(get("/api/payments").header("Authorization", bearer("teller", "TELLER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user").value("teller"));
        mvc.perform(get("/api/admin/users").header("Authorization", bearer("teller", "TELLER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanDoBoth() throws Exception {
        mvc.perform(get("/api/payments").header("Authorization", bearer("admin", "ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/users").header("Authorization", bearer("admin", "ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void methodSecurityOwnershipCheck() throws Exception {
        mvc.perform(get("/api/accounts/alice/balance").header("Authorization", bearer("alice", "CUSTOMER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/accounts/alice/balance").header("Authorization", bearer("teller", "TELLER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/accounts/alice/balance").header("Authorization", bearer("admin", "ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "ops", roles = "ADMIN")
    void withMockUserBypassesTheFilterForUnitStyleTests() throws Exception {
        mvc.perform(post("/api/accounts/alice/freeze")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "teller", roles = "TELLER")
    void freezeRequiresAdminAtMethodLevel() throws Exception {
        mvc.perform(post("/api/accounts/alice/freeze")).andExpect(status().isForbidden());
    }

    @Test
    void loginIssuesTokenAndRejectsBadPassword() throws Exception {
        mvc.perform(post("/api/public/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teller\",\"password\":\"teller-pass\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty());
        mvc.perform(post("/api/public/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teller\",\"password\":\"nope\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/public/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ghost\",\"password\":\"nope\"}"))
                .andExpect(status().isUnauthorized());
    }
}
