package ma.ensat.hirelink.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.ParsedExternalJob;
import ma.ensat.hirelink.service.web.WebJobHttp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** Persistent import of Wadifa Info's CC BY 4.0 public-competition API. */
@Component
public class WadifaInfoJobConnector implements ExternalJobConnector {

    public static final String SOURCE = "WADIFA_INFO";
    private static final Duration MIN_REQUEST_INTERVAL = Duration.ofMinutes(1);

    private final ObjectMapper json = new ObjectMapper();
    private final boolean enabled;
    private final String api;
    private final int maxOffers;
    private Instant lastRequestAt;
    private List<ParsedExternalJob> cached = List.of();

    public WadifaInfoJobConnector(
            @Value("${hirelink.external-jobs.wadifa.enabled:false}") boolean enabled,
            @Value("${hirelink.external-jobs.wadifa.api:https://www.wadifa-info.com/api/v1/concours}") String api,
            @Value("${hirelink.external-jobs.wadifa.max-offers-per-sync:200}") int maxOffers) {
        this.enabled = enabled;
        this.api = api;
        this.maxOffers = Math.max(1, Math.min(500, maxOffers));
    }

    @Override public String sourceCode() { return SOURCE; }
    @Override public String label() { return "Wadifa Info"; }
    @Override public String homeUrl() { return "https://www.wadifa-info.com"; }
    @Override public boolean providerEnabled() { return enabled; }

    @Override
    public synchronized List<ParsedExternalJob> fetchNormalized() {
        if (!enabled) throw new IllegalStateException("Wadifa Info est desactive.");
        Instant now = Instant.now();
        if (lastRequestAt != null && Duration.between(lastRequestAt, now).compareTo(MIN_REQUEST_INTERVAL) < 0) {
            if (!cached.isEmpty()) return cached;
            throw new IllegalStateException("Wadifa Info limite les requetes a une par minute.");
        }
        lastRequestAt = now;
        try {
            String separator = api.contains("?") ? "&" : "?";
            JsonNode root = json.readTree(WebJobHttp.getJson(api + separator + "limit=" + maxOffers));
            JsonNode items = root.path("items");
            if (!items.isArray()) throw new IllegalArgumentException("La reponse Wadifa Info ne contient pas items[].");
            List<ParsedExternalJob> parsed = parse(items);
            cached = List.copyOf(parsed);
            return cached;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Wadifa Info est indisponible.", e);
        }
    }

    @Override
    public List<ParsedExternalJob> fetchNormalized(String boardKey) {
        if (boardKey != null && !boardKey.isBlank()) {
            throw new IllegalArgumentException("Wadifa Info ne possede pas de boards ATS.");
        }
        return fetchNormalized();
    }

    List<ParsedExternalJob> parse(JsonNode items) {
        List<ParsedExternalJob> out = new ArrayList<>();
        for (JsonNode item : items) {
            String title = text(item, "grade");
            String origin = WebJobHttp.deepJobUrl(text(item, "url"));
            if (title == null || origin == null) continue;
            String externalId = text(item, "id");
            if (externalId == null) externalId = origin;
            String employer = text(item, "employer");
            String applyUrl = WebJobHttp.deepJobUrl(text(item, "applyUrl"));
            if (applyUrl == null) {
                applyUrl = WebJobHttp.deepJobUrl(text(item, "official_notice"));
            }
            LocalDate deadline = date(item, "deadline");
            String description = "Concours public au Maroc."
                    + (deadline == null ? "" : " Date limite : " + deadline + ".")
                    + " Source : Wadifa Info (CC BY 4.0).";
            out.add(new ParsedExternalJob(
                    externalId,
                    title,
                    employer == null ? "Employeur public (non precise)" : employer,
                    origin,
                    applyUrl,
                    "Maroc",
                    null,
                    description,
                    null,
                    null,
                    null,
                    dateInstant(item, "published"),
                    null,
                    "MA",
                    "ONSITE",
                    "PUBLIC_COMPETITION",
                    "MOROCCO",
                    "NOT_APPLICABLE",
                    deadline
            ));
            if (out.size() >= maxOffers) break;
        }
        return out;
    }

    private static String text(JsonNode item, String field) {
        JsonNode value = item.get(field);
        if (value == null || value.isNull()) return null;
        String text = value.asText("").trim();
        return text.isEmpty() ? null : text;
    }

    private static LocalDate date(JsonNode item, String field) {
        String value = text(item, field);
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (RuntimeException ignored) {
            try {
                return Instant.parse(value).atZone(ZoneOffset.UTC).toLocalDate();
            } catch (RuntimeException ignoredAgain) {
                return null;
            }
        }
    }

    private static Instant dateInstant(JsonNode item, String field) {
        LocalDate date = date(item, field);
        return date == null ? null : date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
