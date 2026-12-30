package com.qwerty.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.qwerty.legacy.auth0.Auth0ManagementClient;
import com.qwerty.legacy.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class Auth0ManagementClientTest {
    private static final String TENANT = "https://tenant.example.com";

    @Test
    void cachesManagementTokenForUserUpdates() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        Auth0ManagementClient auth0 = client(builder, "m2m-id", "m2m-secret");

        server.expect(requestTo(TENANT + "/oauth/token"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"access_token":"management-token","expires_in":3600,"token_type":"Bearer"}
                        """, APPLICATION_JSON));
        server.expect(requestTo(TENANT + "/api/v2/users/auth0%7Cfamily-user"))
                .andExpect(method(PATCH))
                .andExpect(content().json("{\"blocked\":true}"))
                .andRespond(withSuccess());
        server.expect(requestTo(TENANT + "/api/v2/users/auth0%7Cfamily-user"))
                .andExpect(method(PATCH))
                .andExpect(content().json("{\"blocked\":false}"))
                .andRespond(withSuccess());

        auth0.setBlocked("auth0|family-user", true);
        auth0.setBlocked("auth0|family-user", false);

        server.verify();
    }

    @Test
    void createsDatabaseIdentityWithVerificationEmail() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        Auth0ManagementClient auth0 = client(builder, "m2m-id", "m2m-secret");

        server.expect(requestTo(TENANT + "/oauth/token"))
                .andRespond(withSuccess("{\"access_token\":\"management-token\",\"expires_in\":3600}", APPLICATION_JSON));
        server.expect(requestTo(TENANT + "/api/v2/users"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().json("""
                        {"connection":"Users-DB","email":"new@example.com","email_verified":false,
                         "verify_email":true,"name":"New User"}
                        """, false))
                .andRespond(withSuccess("{\"user_id\":\"auth0|new-user\"}", APPLICATION_JSON));

        assertEquals("auth0|new-user", auth0.createUser("new@example.com", "New User"));
        server.verify();
    }

    @Test
    void sendsPasswordResetThroughConfiguredAuth0Application() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        Auth0ManagementClient auth0 = client(builder, "", "");

        server.expect(requestTo(TENANT + "/dbconnections/change_password"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().json("""
                        {"client_id":"spa-client-id","email":"family@example.com","connection":"Users-DB"}
                        """))
                .andRespond(withSuccess("We have sent you an email", org.springframework.http.MediaType.TEXT_PLAIN));

        auth0.sendPasswordReset("family@example.com");
        server.verify();
    }

    @Test
    void refusesManagementOperationsWithoutServerCredentials() {
        Auth0ManagementClient auth0 = client(RestClient.builder(), "", "");

        ApiException error = assertThrows(ApiException.class, () -> auth0.setBlocked("auth0|user", true));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.status);
        assertTrue(error.getMessage().contains("AUTH0_MGMT_CLIENT_SECRET"));
    }

    private static Auth0ManagementClient client(RestClient.Builder builder, String clientId, String secret) {
        return new Auth0ManagementClient(builder, "tenant.example.com", clientId, secret,
                "spa-client-id", "Users-DB");
    }
}
