package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ActivationHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean InvitationService invitations;

    @Test
    void activationIsPublicAndReturnsNoPasswordHash() throws Exception {
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("ACTIVE");
        user.setPasswordHash("sensitive-hash");
        when(invitations.accept("token", "new-password")).thenReturn(user);
        mvc.perform(post("/api/auth/activate-account")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"token\",\"password\":\"new-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void activationRejectsMissingToken() throws Exception {
        mvc.perform(post("/api/auth/activate-account")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"new-password\"}"))
                .andExpect(status().isBadRequest());
    }
}
