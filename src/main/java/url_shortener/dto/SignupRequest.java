package url_shortener.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class SignupRequest extends AuthRequest {

    @NotBlank(message = "Name cannot be empty")
    @Size(max = 100, message = "Name must be 100 characters or less")
    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? null : name.trim();
    }
}
