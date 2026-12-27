package be.transcode.morningdeck.server.mcp;

import be.transcode.morningdeck.server.config.TestConfig;
import be.transcode.morningdeck.server.config.TestcontainersConfiguration;
import be.transcode.morningdeck.server.core.model.User;
import be.transcode.morningdeck.server.core.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import be.transcode.morningdeck.server.mcp.oauth.ClientMetadataDocumentFetcher;

import java.io.IOException;
import java.net.CookieManager;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the server on a real port, and plays the parts of the app and of the browser of the user. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "application.mcp.enabled=true", "application.cors.allowed-origins=https://app.example.com"})
@ActiveProfiles("test")
@Import(TestConfig.class)
@ContextConfiguration(initializers = TestcontainersConfiguration.class)
abstract class McpIntegrationTest {

    protected static final int PORT = freePort();
    protected static final String BASE_URL = "http://localhost:" + PORT;
    protected static final String MCP_URL = BASE_URL + "/mcp";
    protected static final String REDIRECT_URI = "https://agent.example.com/callback";
    protected static final String PASSWORD = "correct horse";
    protected static final String CODE_VERIFIER = "a-code-verifier-that-is-long-enough-for-pkce-0123456789";

    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @MockitoSpyBean
    protected ClientMetadataDocumentFetcher metadataFetcher;

    protected User alice;
    protected User bob;

    @DynamicPropertySource
    static void serverAddress(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> PORT);
        registry.add("application.mcp.base-url", () -> BASE_URL);
    }

    @BeforeEach
    void createUsers() {
        alice = createUser("alice");
        bob = createUser("bob");
    }

    @AfterEach
    void deleteData() {
        jdbcTemplate.update("DELETE FROM users WHERE id IN (?, ?)", alice.getId(), bob.getId());
        jdbcTemplate.update("DELETE FROM oauth2_registered_client");
    }

    private User createUser(String name) {
        String username = name + "-" + UUID.randomUUID();
        return userRepository.save(User.builder().username(username).name(name).email(username + "@example.com")
                .password(passwordEncoder.encode(PASSWORD)).emailVerified(true).build());
    }

    /** A connected app. */
    protected record Tokens(String clientId, String accessToken, String refreshToken) {
    }

    protected Tokens connect(User user) throws Exception {
        String clientId = registerPublicClient(REDIRECT_URI);
        String code = new Browser().approve(user, authorizationUrl(clientId, REDIRECT_URI, Map.of()));
        return exchangeCode(clientId, code, REDIRECT_URI);
    }

    protected Tokens exchangeCode(String clientId, String code, String redirectUri) throws Exception {
        HttpResponse<String> response = post("/oauth2/token", codeExchange(clientId, code, redirectUri));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode json = objectMapper.readTree(response.body());
        return new Tokens(clientId, json.get("access_token").asText(), json.get("refresh_token").asText());
    }

    protected static Map<String, String> codeExchange(String clientId, String code, String redirectUri) {
        return Map.of("grant_type", "authorization_code", "client_id", clientId, "code", code,
                "redirect_uri", redirectUri, "code_verifier", CODE_VERIFIER, "resource", MCP_URL);
    }

    protected HttpResponse<String> refresh(String clientId, String refreshToken) throws Exception {
        return post("/oauth2/token", Map.of(
                "grant_type", "refresh_token", "client_id", clientId, "refresh_token", refreshToken));
    }

    protected String registerPublicClient(String redirectUri) throws Exception {
        HttpResponse<String> response = register("""
                {"client_name": "Test agent", "redirect_uris": ["%s"], "token_endpoint_auth_method": "none",
                 "grant_types": ["authorization_code", "refresh_token"], "scope": "something else"}
                """.formatted(redirectUri));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return objectMapper.readTree(response.body()).get("client_id").asText();
    }

    protected HttpResponse<String> register(String json) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(BASE_URL + "/oauth2/register"))
                .header("Content-Type", "application/json").header("Origin", "https://agent.example.com").POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    protected static String authorizationUrl(String clientId, String redirectUri, Map<String, String> changes) throws Exception {
        Map<String, String> parameters = new LinkedHashMap<>(Map.of(
                "response_type", "code", "client_id", clientId, "redirect_uri", redirectUri, "state", "state of the app",
                "scope", McpProperties.SCOPE, "code_challenge", codeChallenge(), "code_challenge_method", "S256",
                "resource", MCP_URL));
        changes.forEach((name, value) -> {
            if (value == null) {
                parameters.remove(name);
            } else {
                parameters.put(name, value);
            }
        });
        return BASE_URL + "/oauth2/authorize?" + form(parameters);
    }

    private static String codeChallenge() throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(CODE_VERIFIER.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    protected HttpResponse<String> callMcp(String accessToken) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(MCP_URL))
                .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                .header("Origin", "https://agent.example.com")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}"));
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        return send(request);
    }

    protected HttpResponse<String> get(String path, String bearerToken) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(BASE_URL + path));
        if (bearerToken != null) {
            request.header("Authorization", "Bearer " + bearerToken);
        }
        return send(request);
    }

    protected HttpResponse<String> post(String path, Map<String, String> parameters) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(BASE_URL + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(parameters))));
    }

    protected static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    protected static String form(Map<String, String> parameters) {
        return parameters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + UriUtils.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    protected static Map<String, String> queryOf(String url) {
        return UriComponentsBuilder.fromUriString(url).build().getQueryParams().toSingleValueMap().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> UriUtils.decode(entry.getValue(), StandardCharsets.UTF_8)));
    }

    /** Keeps cookies and submits the forms of the pages, without following redirects. */
    protected static class Browser {

        private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        /** Signs in, approves the app, and returns the authorization code the app receives. */
        String approve(User user, String url) throws Exception {
            String location = submitConsent(signInAndOpen(user, url), true);
            assertThat(queryOf(location)).as(location).containsKey("code");
            return queryOf(location).get("code");
        }

        /** Opens the URL as a user who is not signed in, and returns the page that follows the sign-in. */
        HttpResponse<String> signInAndOpen(User user, String url) throws Exception {
            HttpResponse<String> redirect = open(url);
            assertThat(redirect.statusCode()).as(redirect.body()).isEqualTo(302);
            assertThat(location(redirect)).isEqualTo(BASE_URL + "/oauth2/login");
            HttpResponse<String> signedIn = signIn(user, PASSWORD);
            assertThat(location(signedIn)).isEqualTo(url);
            return openConsentPage(url);
        }

        HttpResponse<String> signIn(User user, String password) throws Exception {
            String csrf = hiddenField(open(BASE_URL + "/oauth2/login").body(), "_csrf");
            return submit("/oauth2/login", Map.of("username", user.getUsername(), "password", password, "_csrf", csrf));
        }

        /** Opens the URL as a user who is signed in. */
        HttpResponse<String> openConsentPage(String url) throws Exception {
            HttpResponse<String> redirect = open(url);
            assertThat(redirect.statusCode()).as(redirect.body()).isEqualTo(302);
            assertThat(location(redirect)).startsWith(BASE_URL + "/oauth2/consent?");
            HttpResponse<String> page = open(location(redirect));
            assertThat(page.statusCode()).as(page.body()).isEqualTo(200);
            return page;
        }

        /** Returns the address the user is sent to. */
        String submitConsent(HttpResponse<String> page, boolean approve) throws Exception {
            Map<String, String> form = new LinkedHashMap<>(Map.of(
                    "client_id", hiddenField(page.body(), "client_id"), "state", hiddenField(page.body(), "state")));
            if (approve) {
                form.put("scope", hiddenField(page.body(), "scope"));
            }
            return location(submit("/oauth2/authorize", form));
        }

        HttpResponse<String> open(String url) throws Exception {
            return client.send(HttpRequest.newBuilder(URI.create(url)).header("Accept", "text/html").build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> submit(String path, Map<String, String> parameters) throws Exception {
            return client.send(HttpRequest.newBuilder(URI.create(BASE_URL + path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    // What browsers send when a page hides its address
                    .header("Origin", "null")
                    .POST(HttpRequest.BodyPublishers.ofString(form(parameters))).build(), HttpResponse.BodyHandlers.ofString());
        }

        static String location(HttpResponse<String> response) {
            return response.headers().firstValue("Location").orElseThrow(
                    () -> new AssertionError("Not a redirect: " + response.statusCode() + " " + response.body()));
        }

        private static String hiddenField(String page, String name) {
            Matcher matcher = Pattern.compile("name=\"" + name + "\" value=\"([^\"]*)\"").matcher(page);
            assertThat(matcher.find()).as("Field %s in %s", name, page).isTrue();
            return matcher.group(1);
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
