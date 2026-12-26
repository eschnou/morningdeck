package be.transcode.morningdeck.server.core.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String VALID_SECRET = "d2VsbCB0aGlzIGlzIGEgdmVyeSBsb25nIHNlY3JldCBrZXkgZm9yIHRlc3Rpbmc=";

    @ParameterizedTest(name = "secret \"{0}\" {1}")
    @DisplayName("Should refuse unusable signing keys")
    @CsvSource({
            "'', is not set",
            "'   ', is not set",
            "not base64!, is not valid base64",
            "dG9vLXNob3J0, is shorter than 256 bits",
            "dGVzdC1qd3Qtc2VjcmV0LWtleS1sb2NhbC1kZXZlbG9wbWVudA, is the old default value"
    })
    void shouldRejectUnusableSecret(String secret, String reason) {
        assertThatThrownBy(() -> serviceWith(secret).validateSecret())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(reason)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    @DisplayName("Should issue and validate tokens with a proper key")
    void shouldRoundTripToken() {
        JwtService service = serviceWith(VALID_SECRET);
        UserDetails user = User.withUsername("alice").password("x").roles("USER").build();

        assertThatCode(service::validateSecret).doesNotThrowAnyException();
        String token = service.generateToken(user);

        assertThat(service.extractUsername(token)).isEqualTo("alice");
        assertThat(service.isTokenValid(token, user)).isTrue();
    }

    private JwtService serviceWith(String secret) {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secretKey", secret);
        ReflectionTestUtils.setField(service, "jwtExpiration", 60_000L);
        return service;
    }
}
