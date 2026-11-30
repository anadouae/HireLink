package ma.ensat.hirelink.service.web;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebJobFetchCacheTest {

    @Test
    void expireApresTtlEtEvinceQuandPlein() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        WebJobFetchCache cache = new WebJobFetchCache(10, now::get);

        cache.put("a", List.of(), 120);
        assertEquals(1, cache.size());
        assertEquals(0, cache.get("a").size());

        now.set(now.get().plusSeconds(121));
        assertNull(cache.get("a"), "expired entry removed on get");

        for (int i = 0; i < 25; i++) {
            cache.put("k" + i, List.of(), 3600);
        }
        assertTrue(cache.size() <= cache.maxEntries(), "cache is bounded");
    }

    @Test
    void getOrLoadSingleFlightOnConcurrentMiss() throws Exception {
        WebJobFetchCache cache = new WebJobFetchCache(50, Instant::now);
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch loaderEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<List<?>>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> cache.getOrLoad("REMOTIVE|java|ALL|", 600, () -> {
                    loads.incrementAndGet();
                    loaderEntered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    return List.of();
                })));
            }
            assertTrue(loaderEntered.await(5, TimeUnit.SECONDS), "one loader should enter");
            // Let waiters pile onto the in-flight future before releasing the loader.
            Thread.sleep(250);
            release.countDown();
            List<?> first = null;
            for (Future<List<?>> f : futures) {
                List<?> got = f.get(10, TimeUnit.SECONDS);
                if (first == null) first = got;
                else assertSame(first, got);
            }
            assertEquals(1, loads.get(), "only one remote load for concurrent misses");
            assertEquals(1, cache.size());
        } finally {
            pool.shutdownNow();
        }
    }
}
