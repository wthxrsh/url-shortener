package url_shortener.integration.support;

import java.util.concurrent.atomic.AtomicInteger;

public final class TestUsers {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private TestUsers() {
    }

    public static String nextName(String prefix) {
        return prefix + "_" + System.nanoTime() + "_" + SEQUENCE.incrementAndGet();
    }

    public static String email(String name) {
        return name.toLowerCase() + "@example.com";
    }
}