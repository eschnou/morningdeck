package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.config.AppConfig;
import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

/** The pages a user sees while connecting an app. */
@Hidden
@Controller
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class OAuthPagesController {

    static final String LOGIN_PATH = "/oauth2/login";
    static final String CONSENT_PATH = "/oauth2/consent";
    static final String ERROR_PATH = "/oauth2/error";

    private final ClientRepository clientRepository;
    private final AuthorizationStore authorizationStore;
    private final AppConfig appConfig;

    @GetMapping(LOGIN_PATH)
    public ModelAndView login(@RequestParam(required = false) String error, CsrfToken csrfToken) {
        return new ModelAndView("oauth/login", Map.of(
                "failed", error != null,
                "appUrl", appConfig.getRootUrl(),
                "csrfParameter", csrfToken.getParameterName(),
                "csrfToken", csrfToken.getToken()));
    }

    @GetMapping(CONSENT_PATH)
    public ModelAndView consent(@RequestParam String state, Authentication user) {
        OAuth2Authorization authorization =
                authorizationStore.findByToken(state, new OAuth2TokenType(OAuth2ParameterNames.STATE));
        if (authorization == null || !authorization.getPrincipalName().equals(user.getName())) {
            return errorPage();
        }
        RegisteredClient client = clientRepository.findById(authorization.getRegisteredClientId());
        OAuth2AuthorizationRequest request = authorization.getAttribute(OAuth2AuthorizationRequest.class.getName());
        String redirectUri = request.getRedirectUri() != null
                ? request.getRedirectUri() : client.getRedirectUris().iterator().next();

        Map<String, Object> model = new HashMap<>();
        model.put("clientId", client.getClientId());
        model.put("state", state);
        model.put("scope", String.join(" ", request.getScopes()));
        model.put("username", user.getName());
        model.put("appName", client.getClientName());
        model.put("verifiedHost", ClientMetadataDocumentFetcher.isDocumentUrl(client.getClientId())
                ? URI.create(client.getClientId()).getHost() : "");
        model.putAll(describeDestination(URI.create(redirectUri)));
        return new ModelAndView("oauth/consent", model);
    }

    @RequestMapping(ERROR_PATH)
    public ModelAndView error() {
        return errorPage();
    }

    private static Map<String, Object> describeDestination(URI redirectUri) {
        boolean web = "https".equals(redirectUri.getScheme()) || "http".equals(redirectUri.getScheme());
        boolean local = !web || ClientMetadata.isLoopbackHost(redirectUri.getHost());
        String destination = web ? redirectUri.getHost() : redirectUri.getScheme() + "://";
        return Map.of("local", local, "destination", destination);
    }

    private static ModelAndView errorPage() {
        return new ModelAndView("oauth/error", Map.of(), HttpStatus.BAD_REQUEST);
    }
}
