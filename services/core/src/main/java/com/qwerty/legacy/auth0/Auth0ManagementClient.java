package com.qwerty.legacy.auth0;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.qwerty.legacy.common.ApiException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Service
public class Auth0ManagementClient {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String domain;
    private final String managementClientId;
    private final String managementClientSecret;
    private final String applicationClientId;
    private final String databaseConnection;
    private final RestClient.Builder clientBuilder;
    private CachedToken cachedToken;

    public Auth0ManagementClient(
            RestClient.Builder clientBuilder,
            @Value("${auth0.domain:}") String domain,
            @Value("${auth0.management.client-id:}") String managementClientId,
            @Value("${auth0.management.client-secret:}") String managementClientSecret,
            @Value("${auth0.application-client-id:}") String applicationClientId,
            @Value("${auth0.database-connection:Username-Password-Authentication}") String databaseConnection) {
        this.clientBuilder = clientBuilder;
        this.domain = domain;
        this.managementClientId = managementClientId;
        this.managementClientSecret = managementClientSecret;
        this.applicationClientId = applicationClientId;
        this.databaseConnection = databaseConnection;
    }

    public String createUser(String email, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("connection", databaseConnection);
        body.put("email", email);
        body.put("password", temporaryPassword());
        body.put("email_verified", false);
        body.put("verify_email", true);
        body.put("name", name);

        CreatedUser created = managementCall("create the Auth0 user", () ->
                managementClient().post().uri("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .headers(headers -> headers.setBearerAuth(managementToken()))
                        .body(body)
                        .retrieve()
                        .body(CreatedUser.class));
        if (created == null || created.userId() == null || created.userId().isBlank()) {
            throw ApiException.badGateway("Auth0 created the user but did not return its identity id");
        }
        return created.userId();
    }

    public void setBlocked(String userId, boolean blocked) {
        managementCall("update the Auth0 user's sign-in status", () -> {
            managementClient().patch().uri("/users/{id}", userId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(managementToken()))
                    .body(Map.of("blocked", blocked))
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    public void deleteUser(String userId) {
        try {
            managementClient().delete().uri("/users/{id}", userId)
                    .headers(headers -> headers.setBearerAuth(managementToken()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return;
            }
            throw managementError("delete the Auth0 user", e);
        } catch (RestClientException e) {
            throw ApiException.unavailable("Could not reach the Auth0 Management API");
        }
    }

    public void sendPasswordReset(String email) {
        if (!hasText(applicationClientId) || !hasText(databaseConnection)) {
            throw ApiException.unavailable("Configure AUTH0_CLIENT_ID and AUTH0_DB_CONNECTION to send password-reset emails");
        }
        try {
            auth0Client().post().uri("/dbconnections/change_password")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("client_id", applicationClientId, "email", email, "connection", databaseConnection))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw ApiException.badGateway("Auth0 rejected the password-reset request (HTTP "
                    + e.getStatusCode().value() + "). Check the database connection configuration");
        } catch (RestClientException e) {
            throw ApiException.unavailable("Could not reach Auth0 to request a password-reset email");
        }
    }

    private synchronized String managementToken() {
        if (!hasText(managementClientId) || !hasText(managementClientSecret)) {
            throw ApiException.unavailable(
                    "Configure AUTH0_MGMT_CLIENT_ID and AUTH0_MGMT_CLIENT_SECRET for Auth0 account management");
        }
        if (cachedToken != null && cachedToken.expiresAt().isAfter(Instant.now().plusSeconds(30))) {
            return cachedToken.value();
        }
        TokenResponse response = managementCall("request a Management API token", () ->
                auth0Client().post().uri("/oauth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of(
                                "grant_type", "client_credentials",
                                "client_id", managementClientId,
                                "client_secret", managementClientSecret,
                                "audience", tenantUrl() + "/api/v2/"))
                        .retrieve()
                        .body(TokenResponse.class));
        if (response == null || !hasText(response.accessToken())) {
            throw ApiException.badGateway("Auth0 did not return a Management API token");
        }
        cachedToken = new CachedToken(response.accessToken(), Instant.now().plusSeconds(Math.max(1, response.expiresIn() - 30)));
        return cachedToken.value();
    }

    private RestClient managementClient() {
        managementTokenConfigurationRequired();
        return clientBuilder.clone().baseUrl(tenantUrl() + "/api/v2").build();
    }

    private RestClient auth0Client() {
        return clientBuilder.clone().baseUrl(tenantUrl()).build();
    }

    private void managementTokenConfigurationRequired() {
        if (!hasText(managementClientId) || !hasText(managementClientSecret)) {
            throw ApiException.unavailable(
                    "Configure AUTH0_MGMT_CLIENT_ID and AUTH0_MGMT_CLIENT_SECRET for Auth0 account management");
        }
    }

    private String tenantUrl() {
        if (!hasText(domain)) {
            throw ApiException.unavailable("Configure AUTH0_DOMAIN to connect to Auth0");
        }
        String host = domain.trim();
        if (host.startsWith("https://")) {
            host = host.substring("https://".length());
        } else if (host.startsWith("http://")) {
            throw ApiException.unavailable("AUTH0_DOMAIN must use HTTPS");
        }
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isBlank() || host.contains("/") || host.contains("?") || host.contains("#")) {
            throw ApiException.unavailable("AUTH0_DOMAIN must be a tenant host name");
        }
        return "https://" + host;
    }

    private <T> T managementCall(String operation, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw managementError(operation, e);
        } catch (RestClientException e) {
            throw ApiException.unavailable("Could not reach Auth0 while attempting to " + operation);
        }
    }

    private ApiException managementError(String operation, RestClientResponseException error) {
        if (error.getStatusCode().value() == 409) {
            return ApiException.conflict("An Auth0 identity with that email already exists");
        }
        if (error.getStatusCode().value() == 404) {
            return ApiException.notFound("The Auth0 identity was not found");
        }
        return ApiException.badGateway("Auth0 could not " + operation + " (HTTP "
                + error.getStatusCode().value() + "). Check the Management API scopes and tenant configuration");
    }

    private static String temporaryPassword() {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        return "Xx9!" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record CachedToken(String value, Instant expiresAt) {}

    private record CreatedUser(@JsonProperty("user_id") String userId) {}

    private record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") long expiresIn) {}
}
