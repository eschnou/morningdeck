package be.transcode.morningdeck.server.mcp;

import be.transcode.morningdeck.server.core.service.JwtService;
import be.transcode.morningdeck.server.core.service.UserService;
import be.transcode.morningdeck.server.mcp.oauth.ClientMetadata;
import be.transcode.morningdeck.server.mcp.oauth.ConnectedAppService;
import be.transcode.morningdeck.server.mcp.oauth.InvalidClientMetadataException;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

class McpAuthorizationIT extends McpIntegrationTest {

    @Autowired
    private JwtService jwtService;
    @Autowired
    private UserService userService;
    @Autowired
    private ConnectedAppService connectedAppService;

    // Discovery

    @Test
    void shouldTellAppsHowToGetAccess() throws Exception {
        HttpResponse<String> unauthorized = callMcp(null);
        assertThat(unauthorized.statusCode()).isEqualTo(401);
        String metadataPath = "/.well-known/oauth-protected-resource/mcp";
        assertThat(unauthorized.headers().firstValue("WWW-Authenticate")).hasValue(
                "Bearer resource_metadata=\"" + BASE_URL + metadataPath + "\", scope=\"news:read\"");

        JsonNode resource = objectMapper.readTree(get(metadataPath, null).body());
        assertThat(resource.get("resource").asText()).isEqualTo(MCP_URL);
        assertThat(resource.get("authorization_servers")).hasSize(1);
        assertThat(resource.get("authorization_servers").get(0).asText()).isEqualTo(BASE_URL);

        HttpResponse<String> response = get("/.well-known/oauth-authorization-server", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode server = objectMapper.readTree(response.body());
        assertThat(server.get("issuer").asText()).isEqualTo(BASE_URL);
        assertThat(server.get("authorization_endpoint").asText()).isEqualTo(BASE_URL + "/oauth2/authorize");
        assertThat(server.get("token_endpoint").asText()).isEqualTo(BASE_URL + "/oauth2/token");
        assertThat(server.get("registration_endpoint").asText()).isEqualTo(BASE_URL + "/oauth2/register");
        assertThat(server.get("code_challenge_methods_supported").toString()).isEqualTo("[\"S256\"]");
        assertThat(server.get("token_endpoint_auth_methods_supported").toString()).contains("\"none\"");
        assertThat(server.get("client_id_metadata_document_supported").asBoolean()).isTrue();
        assertThat(server.has("jwks_uri")).isFalse();
    }

    @Test
    void shouldAnswerNotFoundForOtherMetadata() throws Exception {
        assertThat(get("/.well-known/openid-configuration", null).statusCode()).isEqualTo(404);
        assertThat(get("/.well-known/oauth-authorization-server/mcp", null).statusCode()).isEqualTo(404);
    }

    // Connecting

    @Test
    void shouldConnectRegisteredApp() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        Browser browser = new Browser();

        HttpResponse<String> page = browser.signInAndOpen(alice, authorizationUrl(clientId, REDIRECT_URI, Map.of()));
        assertThat(page.body()).contains("Test agent", "agent.example.com", "not verified", alice.getUsername());
        assertThat(page.headers().firstValue("X-Frame-Options")).hasValue("DENY");

        String location = browser.submitConsent(page, true);
        assertThat(location).startsWith(REDIRECT_URI + "?");
        assertThat(queryOf(location)).containsEntry("state", "state of the app").containsEntry("iss", BASE_URL);

        Tokens tokens = exchangeCode(clientId, queryOf(location).get("code"), REDIRECT_URI);
        HttpResponse<String> tools = callMcp(tokens.accessToken());
        assertThat(tools.statusCode()).isEqualTo(200);
        assertThat(tools.body()).contains("search_news");
    }

    @Test
    void shouldConnectAppWithSecret() throws Exception {
        for (String method : List.of("client_secret_basic", "client_secret_post")) {
            JsonNode client = objectMapper.readTree(register("""
                    {"client_name": "Web agent", "redirect_uris": ["%s"], "token_endpoint_auth_method": "%s"}
                    """.formatted(REDIRECT_URI, method)).body());
            String clientId = client.get("client_id").asText();
            String secret = client.get("client_secret").asText();
            String code = new Browser().approve(alice, authorizationUrl(clientId, REDIRECT_URI, Map.of()));

            var withoutSecret = post("/oauth2/token", codeExchange(clientId, code, REDIRECT_URI));
            assertThat(withoutSecret.statusCode()).isEqualTo(401);

            var parameters = new java.util.HashMap<>(codeExchange(clientId, code, REDIRECT_URI));
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(BASE_URL + "/oauth2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded");
            if (method.equals("client_secret_basic")) {
                request.header("Authorization", "Basic " + java.util.Base64.getEncoder()
                        .encodeToString((clientId + ":" + secret).getBytes()));
            } else {
                parameters.put("client_secret", secret);
            }
            HttpResponse<String> response = send(request.POST(HttpRequest.BodyPublishers.ofString(form(parameters))));
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            String refreshToken = objectMapper.readTree(response.body()).get("refresh_token").asText();
            assertThat(refresh(clientId, refreshToken).statusCode()).as("Refresh without the secret").isEqualTo(401);
        }
    }

    @Test
    void shouldConnectAppWithMetadataDocument() throws Exception {
        String clientId = "https://agent.example.com/client.json";
        ClientMetadata metadata = new ClientMetadata(clientId, "Bank of Trust",
                List.of("http://localhost/callback", REDIRECT_URI), "none");
        doReturn(metadata).when(metadataFetcher).fetch(clientId);
        String redirectUri = "http://localhost:54321/callback";
        Browser browser = new Browser();

        HttpResponse<String> page = browser.signInAndOpen(alice, authorizationUrl(clientId, redirectUri, Map.of()));
        assertThat(page.body()).contains("Allow <strong>agent.example.com</strong>", "app on this device")
                .doesNotContain("Bank of Trust");
        Tokens tokens = exchangeCode(clientId, queryOf(browser.submitConsent(page, true)).get("code"), redirectUri);
        assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(200);

        // The connection survives when the document disappears
        doThrow(new InvalidClientMetadataException("invalid_client_metadata", "gone")).when(metadataFetcher).fetch(clientId);
        jdbcTemplate.update("UPDATE oauth2_registered_client SET metadata_fetched_at = now() - interval '1 day'");
        assertThat(refresh(clientId, tokens.refreshToken()).statusCode()).isEqualTo(200);
    }

    // The user stays in control

    @Test
    void shouldAskForApprovalWhateverTheRequest() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        Browser browser = new Browser();
        browser.approve(alice, authorizationUrl(clientId, REDIRECT_URI, Map.of()));

        for (var change : List.of(Map.of("scope", ""), Map.of("scope", "openid"), Map.of("scope", "admin offline_access"),
                Map.of("prompt", "none"), Map.<String, String>of())) {
            HttpResponse<String> page = browser.openConsentPage(authorizationUrl(clientId, REDIRECT_URI, change));
            assertThat(page.body()).contains("Allow");
        }
    }

    @Test
    void shouldGiveNoAccessWhenUserDenies() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        Browser browser = new Browser();
        String url = authorizationUrl(clientId, REDIRECT_URI, Map.of());
        browser.approve(alice, url);

        // Also when the user approved the same app before
        String location = browser.submitConsent(browser.openConsentPage(url), false);

        assertThat(queryOf(location)).containsEntry("error", "access_denied").containsEntry("iss", BASE_URL)
                .doesNotContainKey("code");
    }

    @Test
    void shouldNotLetAnotherUserAnswer() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        String url = authorizationUrl(clientId, REDIRECT_URI, Map.of());
        HttpResponse<String> page = new Browser().signInAndOpen(alice, url);
        Browser bobsBrowser = new Browser();
        bobsBrowser.signInAndOpen(bob, url);

        assertThat(bobsBrowser.open(page.uri().toString()).statusCode()).isEqualTo(400);
        HttpResponse<String> answer = bobsBrowser.submit("/oauth2/authorize", Map.of("client_id", clientId,
                "state", queryOf(page.uri().toString()).get("state"), "scope", "news:read"));
        assertThat(answer.statusCode()).isEqualTo(400);
        assertThat(answer.body()).contains("cannot be connected");
    }

    @Test
    void shouldRefuseWrongPasswordAndDisabledUser() throws Exception {
        assertThat(Browser.location(new Browser().signIn(alice, "wrong"))).isEqualTo(BASE_URL + "/oauth2/login?error");
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE id = ?", alice.getId());
        assertThat(Browser.location(new Browser().signIn(alice, PASSWORD))).isEqualTo(BASE_URL + "/oauth2/login?error");
        HttpResponse<String> withoutCsrfToken = new Browser().submit("/oauth2/login",
                Map.of("username", bob.getUsername(), "password", PASSWORD));
        assertThat(withoutCsrfToken.headers().firstValue("Location")).isNotEqualTo("http://test.example.com");
        assertThat(withoutCsrfToken.statusCode()).isIn(302, 403);
    }

    // Requests of apps

    @Test
    void shouldNotRedirectToUnknownAddress() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        for (String redirectUri : List.of("https://evil.example.com/callback", REDIRECT_URI + "/other",
                "http://localhost:1234/callback")) {
            HttpResponse<String> response = new Browser().open(authorizationUrl(clientId, redirectUri, Map.of()));
            assertThat(response.statusCode()).as(redirectUri).isEqualTo(400);
            assertThat(response.body()).contains("cannot be connected").doesNotContain("evil");
        }
        assertThat(new Browser().open(authorizationUrl("unknown", REDIRECT_URI, Map.of())).statusCode()).isEqualTo(400);
    }

    @Test
    void shouldAcceptAnyPortOnLocalhostOnly() throws Exception {
        String clientId = registerPublicClient("http://localhost:1111/callback");
        assertThat(new Browser().open(authorizationUrl(clientId, "http://localhost:2222/callback", Map.of())).statusCode())
                .isEqualTo(302);
        for (String redirectUri : List.of("http://localhost:2222/other", "http://localhost.evil.com/callback",
                "http://localhost@evil.com/callback", "http://127.0.0.1:1111/callback")) {
            assertThat(new Browser().open(authorizationUrl(clientId, redirectUri, Map.of())).statusCode())
                    .as(redirectUri).isEqualTo(400);
        }
    }

    @Test
    void shouldRequirePkceAndKnownResource() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        Browser browser = new Browser();

        HttpResponse<String> withoutPkce = browser.open(authorizationUrl(clientId, REDIRECT_URI,
                java.util.Collections.singletonMap("code_challenge", null)));
        assertThat(queryOf(Browser.location(withoutPkce))).containsEntry("error", "invalid_request");
        HttpResponse<String> plainPkce = browser.open(authorizationUrl(clientId, REDIRECT_URI,
                Map.of("code_challenge_method", "plain")));
        assertThat(queryOf(Browser.location(plainPkce))).containsEntry("error", "invalid_request");
        HttpResponse<String> otherResource = browser.open(authorizationUrl(clientId, REDIRECT_URI,
                Map.of("resource", "https://other.example.com/mcp")));
        assertThat(queryOf(Browser.location(otherResource))).containsEntry("error", "invalid_target");
    }

    @Test
    void shouldUseCodeOnlyOnceAndWithItsVerifier() throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        String code = new Browser().approve(alice, authorizationUrl(clientId, REDIRECT_URI, Map.of()));

        var wrongVerifier = new java.util.HashMap<>(codeExchange(clientId, code, REDIRECT_URI));
        wrongVerifier.put("code_verifier", "another-verifier-that-is-also-long-enough-0123456789");
        assertThat(post("/oauth2/token", wrongVerifier).body()).contains("invalid_grant");

        Tokens tokens = exchangeCode(clientId, code, REDIRECT_URI);
        assertThat(post("/oauth2/token", codeExchange(clientId, code, REDIRECT_URI)).body()).contains("invalid_grant");
        assertThat(callMcp(tokens.accessToken()).statusCode()).as("Tokens after the code leaked").isEqualTo(401);
    }

    @Test
    void shouldLimitUnusedRegistrations() throws Exception {
        String connected = connect(alice).clientId();
        jdbcTemplate.update("""
                INSERT INTO oauth2_registered_client (id, client_id, client_id_issued_at, client_name,
                    client_authentication_methods, authorization_grant_types, scopes, client_settings, token_settings)
                SELECT 'filler-' || i, 'filler-' || i, now(), 'x', 'none', 'x', 'x', '{}', '{}' FROM generate_series(1, 1000) i
                """);
        String registration = "{\"redirect_uris\": [\"" + REDIRECT_URI + "\"]}";
        assertThat(register(registration).statusCode()).isEqualTo(503);

        jdbcTemplate.update("UPDATE oauth2_registered_client SET client_id_issued_at = now() - interval '2 hours'");
        assertThat(register(registration).statusCode()).isEqualTo(201);
        assertThat(jdbcTemplate.queryForList("SELECT client_id FROM oauth2_registered_client", String.class))
                .hasSize(2).contains(connected);
    }

    @Test
    void shouldRefuseBadRegistrations() throws Exception {
        for (String redirectUris : List.of("[]", "[\"http://agent.example.com/callback\"]", "[\"javascript:alert(1)\"]",
                "[\"https://agent.example.com/#fragment\"]", "[\"/callback\"]")) {
            HttpResponse<String> response = register("{\"redirect_uris\": " + redirectUris + "}");
            assertThat(response.statusCode()).as(redirectUris).isEqualTo(400);
            assertThat(response.body()).contains("\"error\":\"invalid_redirect_uri\"");
        }
        assertThat(register("not json").body()).contains("invalid_client_metadata");
    }

    @Test
    void shouldNotAllowRequestsFromOtherSites() throws Exception {
        HttpResponse<String> preflight = send(HttpRequest.newBuilder(URI.create(MCP_URL))
                .header("Origin", "https://evil.example.com").header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(preflight.statusCode()).isEqualTo(401);
    }

    // Tokens

    @Test
    void shouldKeepTokensOfAppsAndUsersApart() throws Exception {
        String accessToken = connect(alice).accessToken();
        String loginToken = jwtService.generateToken(userService.loadUserByUsername(alice.getUsername()));

        assertThat(get("/users/me", loginToken).statusCode()).isEqualTo(200);
        assertThat(get("/users/me", accessToken).statusCode()).isEqualTo(401);
        assertThat(callMcp(loginToken).statusCode()).isEqualTo(401);
        assertThat(callMcp("sha256:anything").headers().firstValue("WWW-Authenticate").orElseThrow())
                .contains("error=\"invalid_token\"", "resource_metadata=");
    }

    @Test
    void shouldStoreOnlyHashes() throws Exception {
        Tokens tokens = connect(alice);
        String row = jdbcTemplate.queryForObject(
                "SELECT row_to_json(a)::text FROM oauth2_authorization a", String.class);
        assertThat(row).contains("sha256:").doesNotContain(tokens.accessToken(), tokens.refreshToken(), PASSWORD, "$2a$");

        String storedToken = jdbcTemplate.queryForObject("SELECT access_token_value FROM oauth2_authorization", String.class);
        assertThat(callMcp(storedToken).statusCode()).isEqualTo(401);
    }

    @Test
    void shouldReplaceRefreshTokens() throws Exception {
        Tokens tokens = connect(alice);

        HttpResponse<String> response = refresh(tokens.clientId(), tokens.refreshToken());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode refreshed = objectMapper.readTree(response.body());
        assertThat(refreshed.get("refresh_token").asText()).isNotEqualTo(tokens.refreshToken());
        assertThat(refreshed.get("expires_in").asInt()).isBetween(3500, 3600);
        assertThat(callMcp(refreshed.get("access_token").asText()).statusCode()).isEqualTo(200);
        assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(401);
    }

    @Test
    void shouldTolerateRepeatedRefreshForAMinute() throws Exception {
        Tokens tokens = connect(alice);
        String first = objectMapper.readTree(refresh(tokens.clientId(), tokens.refreshToken()).body()).get("refresh_token").asText();
        String second = objectMapper.readTree(refresh(tokens.clientId(), tokens.refreshToken()).body()).get("refresh_token").asText();
        endGracePeriod();

        // The app may have kept either answer
        assertThat(refresh(tokens.clientId(), first).statusCode()).isEqualTo(200);
        assertThat(refresh(tokens.clientId(), second).statusCode()).isEqualTo(200);
    }

    @Test
    void shouldDisconnectWhenOldRefreshTokenIsUsedAgain() throws Exception {
        Tokens tokens = connect(alice);
        JsonNode refreshed = objectMapper.readTree(refresh(tokens.clientId(), tokens.refreshToken()).body());
        endGracePeriod();

        assertThat(refresh(tokens.clientId(), tokens.refreshToken()).body()).contains("invalid_grant");
        assertThat(callMcp(refreshed.get("access_token").asText()).statusCode()).isEqualTo(401);
        assertThat(refresh(tokens.clientId(), refreshed.get("refresh_token").asText()).body()).contains("invalid_grant");
    }

    @Test
    void shouldNotRefreshForAnotherApp() throws Exception {
        Tokens tokens = connect(alice);
        String otherClient = registerPublicClient(REDIRECT_URI);
        assertThat(refresh(otherClient, tokens.refreshToken()).body()).contains("invalid_grant");
        assertThat(refresh("unknown", tokens.refreshToken()).body()).contains("invalid_client");
        assertThat(refresh(tokens.clientId(), tokens.refreshToken()).statusCode()).isEqualTo(200);
    }

    // Ending a connection

    @Test
    void shouldRevokeTokensOfApp() throws Exception {
        for (boolean useRefreshToken : List.of(true, false)) {
            Tokens tokens = connect(alice);
            String token = useRefreshToken ? tokens.refreshToken() : tokens.accessToken();
            assertThat(revoke(registerPublicClient(REDIRECT_URI), token)).as("By another app").isEqualTo(400);
            assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(200);

            assertThat(revoke(tokens.clientId(), token)).isEqualTo(200);
            assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(401);
            assertThat(refresh(tokens.clientId(), tokens.refreshToken()).body()).contains("invalid_grant");
            assertThat(revoke(tokens.clientId(), token)).as("Already revoked").isEqualTo(200);
        }
    }

    @Test
    void shouldStopAccessOfDisabledUserAtOnce() throws Exception {
        Tokens tokens = connect(alice);
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE id = ?", alice.getId());
        assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(401);
    }

    @Test
    void shouldLetUserDisconnectApp() throws Exception {
        Tokens tokens = connect(alice);
        String aliceToken = jwtService.generateToken(userService.loadUserByUsername(alice.getUsername()));
        String bobToken = jwtService.generateToken(userService.loadUserByUsername(bob.getUsername()));

        JsonNode connected = objectMapper.readTree(get("/users/me/connected-apps", aliceToken).body());
        assertThat(connected.get("mcpUrl").asText()).isEqualTo(MCP_URL);
        assertThat(connected.get("apps")).hasSize(1);
        assertThat(connected.get("apps").get(0).get("name").asText()).isEqualTo("Test agent");
        assertThat(objectMapper.readTree(get("/users/me/connected-apps", bobToken).body()).get("apps")).isEmpty();

        String path = "/users/me/connected-apps/" + connected.get("apps").get(0).get("id").asText();
        assertThat(delete(path, bobToken).statusCode()).isEqualTo(404);
        assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(200);
        assertThat(delete(path, aliceToken).statusCode()).isEqualTo(204);
        assertThat(callMcp(tokens.accessToken()).statusCode()).isEqualTo(401);
        assertThat(refresh(tokens.clientId(), tokens.refreshToken()).body()).contains("invalid_grant");
    }

    @Test
    void shouldCleanUpWhatIsNoLongerUsed() throws Exception {
        Tokens active = connect(alice);
        Tokens expired = connect(bob);
        registerPublicClient(REDIRECT_URI);
        jdbcTemplate.update("UPDATE oauth2_registered_client SET client_id_issued_at = now() - interval '2 days'");
        String recent = registerPublicClient(REDIRECT_URI);
        jdbcTemplate.update("UPDATE oauth2_authorization SET refresh_token_expires_at = now() - interval '1 day' WHERE principal_name = ?",
                bob.getUsername());

        connectedAppService.cleanUp();

        assertThat(jdbcTemplate.queryForList("SELECT client_id FROM oauth2_registered_client", String.class))
                .containsExactlyInAnyOrder(active.clientId(), recent).doesNotContain(expired.clientId());
        assertThat(callMcp(active.accessToken()).statusCode()).isEqualTo(200);
    }

    private int revoke(String clientId, String token) throws Exception {
        return post("/oauth2/revoke", Map.of("client_id", clientId, "token", token)).statusCode();
    }

    private void endGracePeriod() {
        jdbcTemplate.update("UPDATE oauth2_replaced_refresh_token SET used_at = used_at - interval '2 minutes'");
    }

    private static HttpResponse<String> delete(String path, String bearerToken) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(BASE_URL + path)).header("Authorization", "Bearer " + bearerToken).DELETE());
    }
}
