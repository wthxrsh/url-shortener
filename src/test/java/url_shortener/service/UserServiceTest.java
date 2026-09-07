package url_shortener.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import url_shortener.entity.AppUser;
import url_shortener.repository.UserRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository);
    }

    @Test
    void getByEmail_returnsUserWhenFound() {
        AppUser user = new AppUser();
        user.setEmail("you@example.com");
        when(userRepository.findByEmail("you@example.com")).thenReturn(Optional.of(user));

        assertThat(userService.getByEmail("you@example.com")).isEqualTo(user);
    }

    @Test
    void getByEmail_throwsIllegalArgumentExceptionWhenMissing() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getByEmail("missing@example.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}