package com.qwerty.legacy;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

class AccountTest extends ApiTest {
    @Test
    void anonymousCallsAreRejected() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void firstSignInCreatesTheAccountOnce() throws Exception {
        String email = newEmail();
        mvc.perform(get("/api/me").with(as(email))).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("FAMILY"));
        mvc.perform(get("/api/me").with(as(email))).andExpect(status().isOk());
    }

    @Test
    void unverifiedEmailCannotRegister() throws Exception {
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject("auth0|unverified")
                        .claim("https://legacy.qwerty/email", "nobody@example.com")
                        .claim("https://legacy.qwerty/email_verified", false))))
                .andExpect(status().isForbidden());
    }

    @Test
    void standardAuth0ClaimsCanCreateTheAccount() throws Exception {
        String email = newEmail();
        mvc.perform(get("/api/me").with(jwt().jwt(j -> j.subject("auth0|" + email)
                        .claim("email", email)
                        .claim("email_verified", true)
                        .claim("name", "Standard Claims User"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }
}
