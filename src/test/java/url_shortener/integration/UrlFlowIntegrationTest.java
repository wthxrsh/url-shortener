package url_shortener.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import url_shortener.entity.AppUser;
import url_shortener.entity.Url;
import url_shortener.integration.support.LoginResults;
import url_shortener.repository.UrlRepository;
import url_shortener.repository.UserRepository;

import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(InMemoryRedisConfig.class)
class UrlFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UrlRepository urlRepository;

    @Test
    void createShortUrl_returnsSixCharacterCode() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com/articles/spring"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value(org.hamcrest.Matchers.matchesPattern("^[A-Za-z0-9]{6}$")))
                .andExpect(jsonPath("$.clickCount").value(0))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/articles/spring"));
    }

    @Test
    void createShortUrl_withoutAuthenticationReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createShortUrl_withInvalidSchemeReturnsBadRequest() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"ftp://example.com"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createShortUrl_withBlankUrlReturnsBadRequest() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"   "}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createShortUrl_withPastExpirationReturnsBadRequest() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com","expiresAt":"2020-01-01T00:00:00"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createShortUrlWithFutureExpiration_succeeds() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com","expiresAt":"2999-12-31T23:59:59"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiresAt").value("2999-12-31T23:59:59"));
    }

    @Test
    void stats_returnsClickCountAndOwnerSeesOwnLink() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);
        String shortCode = createShortUrl(user, "https://example.com");

        mockMvc.perform(get("/api/urls/{shortCode}/stats", shortCode)
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value(shortCode))
                .andExpect(jsonPath("$.clickCount").value(0));
    }

    @Test
    void stats_forAnotherUsersUrlReturnsForbidden() throws Exception {
        LoginResults.User owner = LoginResults.newUser(mockMvc);
        String shortCode = createShortUrl(owner, "https://example.com");
        LoginResults.User other = LoginResults.newUser(mockMvc);

        mockMvc.perform(get("/api/urls/{shortCode}/stats", shortCode)
                        .header("Authorization", "Bearer " + other.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void stats_forUnknownCodeReturnsNotFound() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(get("/api/urls/nope123/stats")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void stats_reflectClickCountAfterRedirects() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);
        String shortCode = createShortUrl(user, "https://example.com");

        mockMvc.perform(get("/{shortCode}", shortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com"));
        mockMvc.perform(get("/{shortCode}", shortCode))
                .andExpect(status().isFound());

        mockMvc.perform(get("/api/urls/{shortCode}/stats", shortCode)
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clickCount").value(2));
    }

    @Test
    void redirectForUnknownCodeReturnsNotFound() throws Exception {
        mockMvc.perform(get("/nope123"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void redirectForExpiredUrlReturnsNotFound() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);
        AppUser owner = userRepository.findByEmail(user.email()).orElseThrow();

        Url expired = new Url();
        expired.setOriginalUrl("https://example.com");
        expired.setShortCode("expired");
        expired.setCreatedAt(LocalDateTime.now().minusDays(10));
        expired.setExpiresAt(LocalDateTime.now().minusDays(1));
        expired.setClickCount(0L);
        expired.setUser(owner);
        urlRepository.save(expired);

        mockMvc.perform(get("/{shortCode}", "expired"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private String createShortUrl(LoginResults.User user, String originalUrl) throws Exception {
        String response = mockMvc.perform(post("/api/urls")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"%s"}
                                """.formatted(originalUrl)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return JsonPath.parse(response).read("$.shortCode");
    }
}