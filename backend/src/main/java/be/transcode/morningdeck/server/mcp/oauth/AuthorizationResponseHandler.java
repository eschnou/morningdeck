package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.McpProperties;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Sends the user back to the app, with the issuer in the response (RFC 9207), which Spring does not add.
 * When the redirect URI cannot be trusted, the user stays here and sees an error page.
 */
@RequiredArgsConstructor
class AuthorizationResponseHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private final McpProperties properties;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        var authorization = (OAuth2AuthorizationCodeRequestAuthenticationToken) authentication;
        redirect(response, authorization, "code", authorization.getAuthorizationCode().getTokenValue(), null);
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        if (!(exception instanceof OAuth2AuthorizationCodeRequestAuthenticationException authorizationException)
                || authorizationException.getAuthorizationCodeRequestAuthentication() == null
                || authorizationException.getAuthorizationCodeRequestAuthentication().getRedirectUri() == null) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            request.getRequestDispatcher(OAuthPagesController.ERROR_PATH).forward(request, response);
            return;
        }
        OAuth2Error error = authorizationException.getError();
        redirect(response, authorizationException.getAuthorizationCodeRequestAuthentication(),
                "error", error.getErrorCode(), error.getDescription());
    }

    private void redirect(HttpServletResponse response, OAuth2AuthorizationCodeRequestAuthenticationToken authorization,
                          String name, String value, String errorDescription) throws IOException {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(authorization.getRedirectUri());
        addParameter(uri, name, value);
        addParameter(uri, "error_description", errorDescription);
        addParameter(uri, "state", authorization.getState());
        addParameter(uri, "iss", properties.baseUrl());
        response.sendRedirect(uri.build(true).toUriString());
    }

    private static void addParameter(UriComponentsBuilder uri, String name, String value) {
        if (value != null && !value.isEmpty()) {
            uri.queryParam(name, UriUtils.encode(value, StandardCharsets.UTF_8));
        }
    }
}
