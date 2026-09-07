package url_shortener.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisServiceTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private RedisService redisService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        redisService = new RedisService(redisTemplate);
    }

    @Test
    void saveUrl_withTtlDelegatesSetWithExplicitDuration() {
        redisService.saveUrl("abc123", "https://example.com", Duration.ofMinutes(5));

        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(eq("abc123"), eq("https://example.com"), ttl.capture());
        assertThat(ttl.getValue()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void saveUrl_withoutTtlDefaultsToOneHour() {
        redisService.saveUrl("abc123", "https://example.com");

        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(eq("abc123"), eq("https://example.com"), ttl.capture());
        assertThat(ttl.getValue()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void getUrl_readsValueForKey() {
        when(valueOperations.get("abc123")).thenReturn("https://example.com");

        assertThat(redisService.getUrl("abc123")).isEqualTo("https://example.com");
    }

    @Test
    void deleteUrl_removesKey() {
        redisService.deleteUrl("abc123");

        verify(redisTemplate).delete("abc123");
    }
}