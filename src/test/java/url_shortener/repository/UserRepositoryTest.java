package url_shortener.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import url_shortener.entity.AppUser;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class UserRepositoryTest {

    @Autowired
    private UserRepository userRepository;

    @Test
    void saveUser_thenFindByEmail_roundTrips() {
        userRepository.save(newUser("you@example.com"));

        Optional<AppUser> found = userRepository.findByEmail("you@example.com");
        assertThat(found).isPresent();
        assertThat(found.get().getName()).isEqualTo("Harsh");
    }

    @Test
    void findByEmail_returnsEmptyForUnregisteredEmail() {
        assertThat(userRepository.findByEmail("missing@example.com")).isEmpty();
    }

    @Test
    void existsByEmail_reflectsPersistedState() {
        assertThat(userRepository.existsByEmail("you@example.com")).isFalse();

        userRepository.save(newUser("you@example.com"));

        assertThat(userRepository.existsByEmail("you@example.com")).isTrue();
    }

    @Test
    void emailIsUniqueAtDatabaseLevel() {
        userRepository.save(newUser("you@example.com"));
        userRepository.flush();

        assertThatThrownBy(() -> userRepository.saveAndFlush(newUser("you@example.com")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private AppUser newUser(String email) {
        AppUser user = new AppUser();
        user.setName("Harsh");
        user.setEmail(email);
        user.setPasswordHash("$2a$10$dummyhash");
        user.setCreatedAt(LocalDateTime.now());
        return user;
    }
}