package url_shortener.integration.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class LoginResults {

    private LoginResults() {
    }

    public record User(String token, String email) {
    }

    public static User newUser(MockMvc mockMvc) throws Exception {
        String name = TestUsers.nextName("user");
        String email = TestUsers.email(name);

        String response = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","email":"%s","password":"password123"}
                                """.formatted(name, email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String token = JsonPath.parse(response).read("$.token");
        return new User(token, email);
    }
}