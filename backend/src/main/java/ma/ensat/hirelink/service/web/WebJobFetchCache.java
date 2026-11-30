package ma.ensat.hirelink.service.web;

import ma.ensat.hirelink.service.WebJobDiscovery.DiscoveredJob;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Cache mémoire court pour respecter les quotas des APIs publiques
 * (Remotive conseille ≤4 req/jour et bloque &gt;2/min).
 * Borné ({@code maxEntries}) : évince les entrées expirées puis la plus ancienne, comme
 * {@link WebSearchResultCache} — évite une croissance mémoire illimitée sous trafic varié.
 * Single-flight via {@link #getOrLoad} : un miss concurrent ne déclenche qu'un seul chargement.
 */
@Component
public class WebJobFetchCache {

    private record Entry(Instant expiresAt, List<DiscoveredJob> jobs) {}

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<List<DiscoveredJob>>> inFlight = new ConcurrentHashMap<>();
    private final int maxEntries;
    private final Supplier<Instant> clock;

    @Autowired
    public WebJobFetchCache(
            @Value("${hirelink.web-search.fetch-cache-max-entries:500}") int maxEntries) {
        this(maxEntries, Instant::now);
    }

    /** Hors Spring (tests unitaires / fixtures). */
    public WebJobFetchCache() {
        this(500, Instant::now);
    }

    /** Constructeur de test (horloge injectable). */
    public WebJobFetchCache(int maxEntries, Supplier<Instant> clock) {
        this.maxEntries = Math.max(10, maxEntries);
        this.clock = clock == null ? Instant::now : clock;
    }

    public List<DiscoveredJob> get(String key) {
        Entry e = store.get(key);
        if (e == null) return null;
        if (!clock.get().isBefore(e.expiresAt())) {
            store.remove(key, e);
            return null;
        }
        return e.jobs();
    }

    public void put(String key, List<DiscoveredJob> jobs, long ttlSeconds) {
        Instant now = clock.get();
        if (store.size() >= maxEntries) {
            store.entrySet().removeIf(en -> !now.isBefore(en.getValue().expiresAt()));
            if (store.size() >= maxEntries) {
                store.entrySet().stream()
                        .min(java.util.Comparator.comparing(en -> en.getValue().expiresAt()))
                        .ifPresent(en -> store.remove(en.getKey(), en.getValue()));
            }
        }
        store.put(key, new Entry(now.plusSeconds(Math.max(60, ttlSeconds)),
                jobs == null ? List.of() : List.copyOf(jobs)));
    }

    /**
     * Retourne la valeur en cache, ou charge une seule fois si plusieurs fils
     * manquent la même clé en même temps (single-flight).
     */
    public List<DiscoveredJob> getOrLoad(String key, long ttlSeconds, Supplier<List<DiscoveredJob>> loader) {
        List<DiscoveredJob> hit = get(key);
        if (hit != null) return hit;

        CompletableFuture<List<DiscoveredJob>> created = new CompletableFuture<>();
        CompletableFuture<List<DiscoveredJob>> existing = inFlight.putIfAbsent(key, created);
        if (existing != null) {
            return existing.join();
        }
        try {
            List<DiscoveredJob> loaded = loader == null ? List.of() : loader.get();
            List<DiscoveredJob> safe = loaded == null ? List.of() : List.copyOf(loaded);
            put(key, safe, ttlSeconds);
            created.complete(safe);
            return safe;
        } catch (RuntimeException e) {
            created.completeExceptionally(e);
            throw e;
        } catch (Exception e) {
            RuntimeException wrapped = new IllegalStateException(e.getMessage(), e);
            created.completeExceptionally(wrapped);
            throw wrapped;
        } finally {
            inFlight.remove(key, created);
        }
    }

    public int size() {
        return store.size();
    }

    public int maxEntries() {
        return maxEntries;
    }
}
