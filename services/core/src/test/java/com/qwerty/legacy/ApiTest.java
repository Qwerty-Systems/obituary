package com.qwerty.legacy;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Needs PostgreSQL (see DB_URL). Tokens are stubbed; no call is made to Auth0. */
@SpringBootTest(properties = {
        "app.secret=test-secret-test-secret-test-secret-000",
        "app.payments.provider=mock",
        "app.storage.dir=target/test-media",
        "app.media.transcoding.enabled=false",
        "app.admin-emails=admin@example.com"
})
@AutoConfigureMockMvc
abstract class ApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;

    static RequestPostProcessor as(String email) {
        return jwt().jwt(j -> j.subject("auth0|" + email)
                .claim("https://legacy.qwerty/email", email)
                .claim("https://legacy.qwerty/email_verified", true));
    }

    static String newEmail() {
        return "u" + UUID.randomUUID() + "@example.com";
    }
}
