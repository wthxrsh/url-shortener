package url_shortener.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import url_shortener.dto.AuthRequest;
import url_shortener.dto.AuthResponse;
import url_shortener.dto.SignupRequest;
import url_shortener.entity.AppUser;
import url_shortener.exception.InvalidCredentialsException;
import url_shortener.exception.UserAlreadyExistsException;
import url_shortener.repository.UserRepository;
import url_shortener.security.JwtService;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
    }

    @Test
    void signup_persistsUserWithHashedPasswordAndReturnsToken() {
        when(userRepository.existsByEmail("you@example.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("$2a$10$hashed");
        when(userRepository.save(any(AppUser.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtService.generateToken("you@example.com")).thenReturn("jwt-token");
        SignupRequest request = new SignupRequest();
        request.setName("  Harsh  ");
        request.setEmail("YOU@example.com");
        request.setPassword("password123");

        AuthResponse response = authService.signup(request);

        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getName()).isEqualTo("Harsh");
        assertThat(response.getEmail()).isEqualTo("you@example.com");

        ArgumentCaptor<AppUser> captor = ArgumentCaptor.forClass(AppUser.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("$2a$10$hashed");
        assertThat(captor.getValue().getPasswordHash()).isNotEqualTo("password123");
        verify(passwordEncoder).encode("password123");
    }

    @Test
    void signup_rejectsAlreadyRegisteredEmail() {
        when(userRepository.existsByEmail("you@example.com")).thenReturn(true);
        SignupRequest request = new SignupRequest();
        request.setName("Harsh");
        request.setEmail("you@example.com");
        request.setPassword("password123");

        assertThatThrownBy(() -> authService.signup(request))
                .isInstanceOf(UserAlreadyExistsException.class);

        verify(userRepository, never()).save(any(AppUser.class));
    }

    @Test
    void login_returnsTokenForValidCredentials() {
        AppUser user = new AppUser();
        user.setName("Harsh");
        user.setEmail("you@example.com");
        user.setPasswordHash("$2a$10$hashed");
        when(userRepository.findByEmail("you@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password123", "$2a$10$hashed")).thenReturn(true);
        when(jwtService.generateToken("you@example.com")).thenReturn("jwt-token");
        AuthRequest request = new AuthRequest();
        request.setEmail("you@example.com");
        request.setPassword("password123");

        AuthResponse response = authService.login(request);

        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getEmail()).isEqualTo("you@example.com");
    }

    @Test
    void login_rejectsUnknownEmail() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        AuthRequest request = new AuthRequest();
        request.setEmail("nobody@example.com");
        request.setPassword("password123");

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void login_rejectsIncorrectPassword() {
        AppUser user = new AppUser();
        user.setName("Harsh");
        user.setEmail("you@example.com");
        user.setPasswordHash("$2a$10$hashed");
        when(userRepository.findByEmail("you@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong-password", "$2a$10$hashed")).thenReturn(false);
        AuthRequest request = new AuthRequest();
        request.setEmail("you@example.com");
        request.setPassword("wrong-password");

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(jwtService, never()).generateToken(any());
    }
}