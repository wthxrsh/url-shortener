package url_shortener.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import url_shortener.entity.AppUser;
import url_shortener.entity.Url;
import url_shortener.exception.UrlNotFoundException;
import url_shortener.repository.UrlRepository;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    @Mock
    private UrlRepository urlRepository;

    @Mock
    private RedisService redisService;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        urlService = new UrlService(urlRepository, redisService);
    }

    private Url newUrl(String shortCode, String originalUrl, LocalDateTime expiresAt, AppUser user) {
        Url url = new Url();
        url.setShortCode(shortCode);
        url.setOriginalUrl(originalUrl);
        url.setExpiresAt(expiresAt);
        url.setCreatedAt(LocalDateTime.now());
        url.setClickCount(0L);
        url.setUser(user);
        return url;
    }

    @Test
    void createShortUrl_persistsManualUrlAndCachesWithoutExpiry() {
        when(urlRepository.save(any(Url.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        AppUser user = newUser();

        Url result = urlService.createShortUrl("https://example.com", null, user);

        assertThat(result.getShortCode()).hasSize(6);
        assertThat(result.getOriginalUrl()).isEqualTo("https://example.com");
        assertThat(result.getClickCount()).isZero();
        assertThat(result.getExpiresAt()).isNull();

        verify(urlRepository).save(any(Url.class));
        verify(redisService).saveUrl(eq(result.getShortCode()), eq("https://example.com"));
    }

    @Test
    void createShortUrl_withFutureExpiryCachesWithComputedTtl() {
        when(urlRepository.save(any(Url.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        LocalDateTime expiresAt = LocalDateTime.now().plusDays(2);

        Url result = urlService.createShortUrl("https://example.com", expiresAt, newUser());

        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(redisService).saveUrl(eq(result.getShortCode()), eq("https://example.com"), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue()).isPositive();
    }

    @Test
    void createShortUrl_withPastExpiryThrowsIllegalArgumentException() {
        LocalDateTime past = LocalDateTime.now().minusMinutes(5);

        assertThatThrownBy(() ->
                urlService.createShortUrl("https://example.com", past, newUser()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("future");

        verify(urlRepository, never()).save(any(Url.class));
    }

    @Test
    void createShortUrl_retriesWhenGeneratedCodeAlreadyExists() {
        when(urlRepository.save(any(Url.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(urlRepository.existsByShortCode(anyString()))
                .thenReturn(true)
                .thenReturn(false);

        Url result = urlService.createShortUrl("https://example.com", null, newUser());

        assertThat(result.getShortCode()).hasSize(6);
        verify(urlRepository, atLeast(2)).existsByShortCode(anyString());
        verify(urlRepository, times(1)).save(any(Url.class));
    }

    @Test
    void getOriginalUrl_cacheHitReturnsCachedUrlAndIncrementsClick() {
        when(redisService.getUrl("abc123")).thenReturn("https://example.com");
        Url url = newUrl("abc123", "https://example.com", null, null);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        String result = urlService.getOriginalUrl("abc123");

        assertThat(result).isEqualTo("https://example.com");
        assertThat(url.getClickCount()).isEqualTo(1L);
        verify(urlRepository).save(url);
        verify(urlRepository, never()).findByShortCode("unknown");
    }

    @Test
    void getOriginalUrl_cacheMissLoadsFromRepositoryRepopulatesCache() {
        when(redisService.getUrl("abc123")).thenReturn(null);
        Url url = newUrl("abc123", "https://example.com/long", null, null);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        String result = urlService.getOriginalUrl("abc123");

        assertThat(result).isEqualTo("https://example.com/long");
        assertThat(url.getClickCount()).isEqualTo(1L);
        verify(urlRepository).save(url);
        verify(redisService).saveUrl("abc123", "https://example.com/long");
    }

    @Test
    void getOriginalUrl_unknownCodeThrowsUrlNotFoundException() {
        when(redisService.getUrl("nope")).thenReturn(null);
        when(urlRepository.findByShortCode("nope")).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> urlService.getOriginalUrl("nope"))
                .isInstanceOf(UrlNotFoundException.class)
                .hasMessageContaining("not found");

        verify(urlRepository, never()).save(any(Url.class));
    }

    @Test
    void getOriginalUrl_expiredUrlThrowsUrlNotFoundExceptionAndDoesNotCache() {
        when(redisService.getUrl("abc123")).thenReturn(null);
        Url url = newUrl("abc123", "https://example.com", LocalDateTime.now().minusMinutes(1), null);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        assertThatThrownBy(() -> urlService.getOriginalUrl("abc123"))
                .isInstanceOf(UrlNotFoundException.class)
                .hasMessageContaining("expired");

        verify(redisService, never()).saveUrl(anyString(), anyString());
        verify(redisService, never()).saveUrl(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void getOriginalUrl_expiredUrlRepopulatesCacheWithRemainingTtl() {
        when(redisService.getUrl("abc123")).thenReturn(null);
        Url url = newUrl("abc123", "https://example.com", LocalDateTime.now().plusHours(3), null);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        urlService.getOriginalUrl("abc123");

        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(redisService).saveUrl(eq("abc123"), eq("https://example.com"), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue()).isPositive();
    }

    @Test
    void getStatistics_returnsUrlWhenRequesterIsOwner() {
        AppUser owner = newUser();
        ReflectionTestUtils.setField(owner, "id", 7L);
        Url url = newUrl("abc123", "https://example.com", null, owner);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        Url stats = urlService.getStatistics("abc123", owner);

        assertThat(stats).isEqualTo(url);
    }

    @Test
    void getStatistics_throwsAccessDeniedForNonOwner() {
        AppUser owner = newUser();
        ReflectionTestUtils.setField(owner, "id", 1L);
        AppUser other = newUser();
        ReflectionTestUtils.setField(other, "id", 2L);
        Url url = newUrl("abc123", "https://example.com", null, owner);
        when(urlRepository.findByShortCode("abc123")).thenReturn(java.util.Optional.of(url));

        assertThatThrownBy(() -> urlService.getStatistics("abc123", other))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getStatistics_throwsUrlNotFoundExceptionWhenMissing() {
        when(urlRepository.findByShortCode("nope")).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> urlService.getStatistics("nope", newUser()))
                .isInstanceOf(UrlNotFoundException.class);
    }

    private AppUser newUser() {
        AppUser user = new AppUser();
        user.setName("Harsh");
        user.setEmail("you@example.com");
        user.setPasswordHash("$2a$10$dummyhash");
        user.setCreatedAt(LocalDateTime.now());
        return user;
    }
}