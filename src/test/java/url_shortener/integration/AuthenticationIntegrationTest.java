package url_shortener.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import url_shortener.integration.support.LoginResults;
import url_shortener.integration.support.TestUsers;
import url_shortener.security.JwtService;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(InMemoryRedisConfig.class)
class AuthenticationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void signup_createsAccountReturnsTokenStatus201() throws Exception {
        String name = TestUsers.nextName("signup");
        String email = TestUsers.email(name);

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","email":"%s","password":"password123"}
                                """.formatted(name, email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.name").value(name))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void signup_withAlreadyRegisteredEmailReturnsConflict() throws Exception {
        String email = TestUsers.email(TestUsers.nextName("dup"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Harsh","email":"%s","password":"password123"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Harsh","email":"%s","password":"password123"}
                                """.formatted(email)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void signup_withBlankNameReturnsBadRequest() throws Exception {
        String email = TestUsers.email(TestUsers.nextName("blank"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"%s","password":"password123"}
                                """.formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void signup_withInvalidEmailReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Harsh","email":"not-an-email","password":"password123"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void signup_withShortPasswordReturnsBadRequest() throws Exception {
        String email = TestUsers.email(TestUsers.nextName("short"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Harsh","email":"%s","password":"short"}
                                """.formatted(email)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void login_withValidCredentialsReturnsToken() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123"}
                                """.formatted(user.email())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value(user.email()));
    }

    @Test
    void login_withUnknownEmailReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nobody@example.com","password":"password123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void login_withWrongPasswordReturnsUnauthorized() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"wrongpassword"}
                                """.formatted(user.email())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withoutTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/urls/anything/stats"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withInvalidTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/urls/anything/stats")
                        .header("Authorization", "Bearer not-a-valid-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpoint_withExpiredTokenReturnsUnauthorized() throws Exception {
        JwtService jwtService = new JwtService(
                "TXlTdXBlclNlY3VyZUp3dFNlY3JldEtleUZvclVybFNob3J0ZW5lckFwcDIwMjZNeVN1cGVyU2VjdXJlS2V5",
                -1L);
        String expiredToken = jwtService.generateToken("you@example.com");

        mockMvc.perform(get("/api/urls/anything/stats")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bearerTokenFromSignupAuthorizesProtectedEndpoint() throws Exception {
        LoginResults.User user = LoginResults.newUser(mockMvc);

        String shortCode = JsonPath.parse(
                mockMvc.perform(post("/api/urls")
                                .header("Authorization", "Bearer " + user.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"originalUrl":"https://example.com"}
                                        """))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).read("$.shortCode");

        mockMvc.perform(get("/api/urls/{shortCode}/stats", shortCode)
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value(shortCode));
    }
}