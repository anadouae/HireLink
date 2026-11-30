package ma.ensat.hirelink.service.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.TextMatcher;
import ma.ensat.hirelink.service.WebJobDiscovery.DiscoveredJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Concours publics Maroc — API ouverte Wadifa Info, licence CC BY 4.0, attribution obligatoire. */
@Component
public class WadifaInfoWebJobSource implements WebJobSource {

    public static final String CODE = "WADIFA_INFO";

    private final ObjectMapper mapper = new ObjectMapper();
    private final JobGeoVerifier geo;
    private final WebJobFetchCache cache;
    private final boolean enabled;
    private final String api;
    private final long cacheTtlSec;

    public WadifaInfoWebJobSource(
            JobGeoVerifier geo,
            WebJobFetchCache cache,
            @Value("${hirelink.web-search.wadifa.enabled:false}") boolean enabled,
            @Value("${hirelink.web-search.wadifa.api:https://www.wadifa-info.com/api/v1/concours}") String api,
            @Value("${hirelink.web-search.wadifa.cache-ttl-sec:3600}") long cacheTtlSec) {
        this.geo = geo;
        this.cache = cache;
        this.enabled = enabled;
        this.api = api;
        this.cacheTtlSec = Math.max(3600, cacheTtlSec);
    }

    @Override public String code() { return CODE; }
    @Override public String label() { return "Wadifa Info"; }
    @Override public String homeUrl() { return "https://www.wadifa-info.com"; }
    @Override public String coverageNote() {
        return "Wadifa Info : concours publics marocains. Source : Wadifa Info, licence CC BY 4.0.";
    }
    @Override public Set<String> countryHints() { return Set.of("MA"); }
    @Override public boolean isReady() { return enabled; }
    @Override public String notReadyReason() {
        return enabled ? "" : "Wadifa Info désactivé (hirelink.web-search.wadifa.enabled=false).";
    }

    @Override
    public List<DiscoveredJob> fetch(String query, String countryCode, String location, int limit) {
        if (!enabled) return List.of();
        if (countryCode != null && !"MA".equalsIgnoreCase(countryCode) && !"MAROC".equalsIgnoreCase(countryCode)) {
            return List.of();
        }
        String q = query == null ? "" : TextMatcher.fold(query);
        String cacheKey = "WADIFA_INFO|" + q + "|" + (location == null ? "" : location.toLowerCase());
        List<DiscoveredJob> cached = cache.getOrLoad(cacheKey, cacheTtlSec,
                () -> loadRemote(query, countryCode, location, limit));
        return cached.size() <= limit ? cached : cached.subList(0, limit);
    }

    private List<DiscoveredJob> loadRemote(String query, String countryCode, String location, int limit) {
        String q = query == null ? "" : TextMatcher.fold(query);
        try {
            JsonNode root = mapper.readTree(WebJobHttp.getJson(api + "?limit=2000"));
            JsonNode items = root.path("items");
            if (!items.isArray()) return List.of();
            List<DiscoveredJob> out = new ArrayList<>();
            for (JsonNode item : items) {
                String title = text(item, "grade");
                String deep = WebJobHttp.deepJobUrl(text(item, "url"));
                if (title == null || deep == null) continue;
                String employer = text(item, "employer");
                if (!q.isBlank()) {
                    String blob = TextMatcher.fold(title + " " + (employer == null ? "" : employer));
                    if (!blob.contains(q) && !allWords(q, blob)) continue;
                }
                Instant published = date(item, "published");
                Instant deadline = date(item, "deadline");
                String description = "Concours public au Maroc."
                        + (deadline == null ? "" : " Date limite : " + item.path("deadline").asText())
                        + " Source : Wadifa Info.";
                DiscoveredJob job = new DiscoveredJob(
                        title,
                        employer == null ? "Employeur public marocain" : employer,
                        "Maroc",
                        "Maroc",
                        "MA",
                        "CDI",
                        "SUR_SITE",
                        null,
                        description,
                        deep,
                        deep,
                        code(),
                        label(),
                        homeUrl()).withDetails(published, null, null, null);
                if (!geo.matches(job, countryCode, location)) continue;
                out.add(job);
                if (out.size() >= Math.max(limit, 40)) break;
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Wadifa Info indisponible : " + e.getMessage(), e);
        }
    }

    private static boolean allWords(String qFold, String blob) {
        for (String word : qFold.split("\\s+")) {
            if (word.length() >= 3 && !blob.contains(word)) return false;
        }
        return true;
    }

    private static Instant date(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null) return null;
        try {
            return LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        String text = value.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }
}
