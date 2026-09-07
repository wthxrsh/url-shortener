package url_shortener.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String SECRET =
            "TXlTdXBlclNlY3VyZUp3dFNlY3JldEtleUZvclVybFNob3J0ZW5lckFwcDIwMjZNeVN1cGVyU2VjdXJlS2V5";
    private static final long EXPIRATION_MS = 86_400_000L;

    private final JwtService jwtService =
            new JwtService(SECRET, EXPIRATION_MS);

    @Test
    void generateToken_returnsCompactJwtWithGivenSubject() {
        String token = jwtService.generateToken("you@example.com");

        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);
        assertThat(jwtService.extractEmail(token)).isEqualTo("you@example.com");
    }

    @Test
    void extractEmail_returnsSubjectOfToken() {
        String token = jwtService.generateToken("user@example.com");

        assertThat(jwtService.extractEmail(token)).isEqualTo("user@example.com");
    }

    @Test
    void isValid_returnsTrueForValidNonExpiredToken() {
        String token = jwtService.generateToken("you@example.com");

        assertThat(jwtService.isValid(token, "you@example.com")).isTrue();
    }

    @Test
    void isValid_returnsFalseWhenSubjectDoesNotMatch() {
        String token = jwtService.generateToken("you@example.com");

        assertThat(jwtService.isValid(token, "someone-else@example.com")).isFalse();
    }

    @Test
    void isValid_returnsFalseForExpiredToken() {
        JwtService shortLived = new JwtService(SECRET, -1L);
        String token = shortLived.generateToken("you@example.com");

        assertThat(shortLived.isValid(token, "you@example.com")).isFalse();
    }

    @Test
    void isValid_returnsFalseForTamperedToken() {
        String token = jwtService.generateToken("you@example.com");
        String tampered = token.substring(0, token.length() - 1) +
                (token.endsWith("a") ? "b" : "a");

        assertThat(jwtService.isValid(tampered, "you@example.com")).isFalse();
    }

    @Test
    void tokensForDifferentSubjectsAreDistinct() {
        String first = jwtService.generateToken("a@example.com");
        String second = jwtService.generateToken("b@example.com");

        assertThat(first).isNotEqualTo(second);
    }
}