package url_shortener.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import url_shortener.entity.AppUser;
import url_shortener.entity.Url;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class UrlRepositoryTest {

    @Autowired
    private UrlRepository urlRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void saveUrl_thenFindByShortCode_roundTrips() {
        AppUser owner = saveUser("owner1@example.com");
        Url url = newUrl("abc123", "https://example.com", owner);

        urlRepository.save(url);

        Optional<Url> found = urlRepository.findByShortCode("abc123");
        assertThat(found).isPresent();
        assertThat(found.get().getOriginalUrl()).isEqualTo("https://example.com");
        assertThat(found.get().getClickCount()).isZero();
        assertThat(found.get().getUser().getId()).isEqualTo(owner.getId());
    }

    @Test
    void existsByShortCode_reflectsPersistedState() {
        assertThat(urlRepository.existsByShortCode("zzz999")).isFalse();

        Url url = newUrl("zzz999", "https://example.com", saveUser("owner2@example.com"));
        urlRepository.save(url);

        assertThat(urlRepository.existsByShortCode("zzz999")).isTrue();
    }

    @Test
    void findByShortCode_returnsEmptyForMissingCode() {
        assertThat(urlRepository.findByShortCode("missing")).isEmpty();
    }

    @Test
    void clickCountIsPersistedAcrossReload() {
        AppUser owner = saveUser("owner3@example.com");
        Url url = urlRepository.save(newUrl("cnt001", "https://example.com", owner));
        urlRepository.flush();

        url.setClickCount(5L);
        urlRepository.save(url);
        urlRepository.flush();

        entityManager.clear();

        Optional<Url> reloaded = urlRepository.findByShortCode("cnt001");
        assertThat(reloaded).isPresent();
        assertThat(reloaded.get().getClickCount()).isEqualTo(5L);
    }

    @Test
    void shortCodeIsUniqueAtDatabaseLevel() {
        AppUser owner = saveUser("owner4@example.com");
        urlRepository.save(newUrl("dup123", "https://example.com", owner));
        urlRepository.flush();

        assertThatThrownBy(() ->
                urlRepository.saveAndFlush(newUrl("dup123", "https://other.com", owner)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Url newUrl(String shortCode, String originalUrl, AppUser owner) {
        Url url = new Url();
        url.setOriginalUrl(originalUrl);
        url.setShortCode(shortCode);
        url.setCreatedAt(LocalDateTime.now());
        url.setClickCount(0L);
        url.setUser(owner);
        return url;
    }

    private AppUser saveUser(String email) {
        AppUser user = new AppUser();
        user.setName("Harsh");
        user.setEmail(email);
        user.setPasswordHash("$2a$10$dummyhash");
        user.setCreatedAt(LocalDateTime.now());
        return userRepository.save(user);
    }
}