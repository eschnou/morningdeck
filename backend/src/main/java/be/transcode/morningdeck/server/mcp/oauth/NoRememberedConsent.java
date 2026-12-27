package be.transcode.morningdeck.server.mcp.oauth;

import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;

/**
 * Forgets consents, so that the user is asked each time an app connects. Remembering them would let anyone who can
 * pass for a known app connect without the user noticing.
 */
class NoRememberedConsent implements OAuth2AuthorizationConsentService {

    @Override
    public void save(OAuth2AuthorizationConsent consent) {
        // Never remembered
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consent) {
        // Never remembered
    }

    @Override
    public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
        return null;
    }
}
