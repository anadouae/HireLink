package ma.ensat.hirelink.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.ParsedExternalJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Teletravail.ma — flux JSON Feed public (offres remote et éligibilité Maroc). Désactivé : les conditions
 * d'utilisation ne prévoient aucune réutilisation par un tiers ; activation après accord écrit.
 */
@Component
public class TeletravailMaFeedConnector extends ListingOnlyFeedConnector {

    public static final String SOURCE = "TELETRAVAIL_MA";
    private final ObjectMapper json = new ObjectMapper();

    public TeletravailMaFeedConnector(
            @Value("${hirelink.external-jobs.teletravail.enabled:false}") boolean enabled,
            @Value("${hirelink.external-jobs.teletravail.feed:https://teletravail.ma/flux/emplois.json}") String feed) {
        super(enabled, feed);
    }

    @Override public String sourceCode() { return SOURCE; }
    @Override public String label() { return "Teletravail.ma"; }
    @Override public String homeUrl() { return "https://teletravail.ma"; }
    @Override protected String accept() { return "application/feed+json, application/json"; }

    @Override
    public List<ParsedExternalJob> parse(String body) throws Exception {
        JsonNode items = json.readTree(body).path("items");
        if (!items.isArray()) throw new IllegalArgumentException("Flux Teletravail.ma sans items[].");
        List<ParsedExternalJob> out = new ArrayList<>();
        for (JsonNode n : items) {
            String url = n.path("url").asText("");
            String title = n.path("title").asText("");
            if (!url.startsWith("https://teletravail.ma/emploi/") || title.isBlank()) continue;
            String employer = n.path("authors").path(0).path("name").asText("");
            JsonNode meta = n.path("_teletravail");
            String eligibility = meta.path("morocco_eligibility").asText("");
            boolean accepted = eligibility.toLowerCase().contains("accept");
            String loc = meta.path("location").asText("");
            out.add(new ParsedExternalJob(
                    clip(n.path("id").asText(url), 160), clip(title, 200),
                    clip(employer.isBlank() ? "Employeur (voir l'annonce)" : employer, 200),
                    url, url,
                    clip("Télétravail" + (loc.isBlank() ? "" : " · " + loc), 160), null,
                    listingNote(label()), null, null, null, date(n.path("date_published").asText(null)), null,
                    accepted ? "MA" : null, "REMOTE", "JOB", "REMOTE", accepted ? "CONFIRMED" : "UNKNOWN", null));
        }
        return out;
    }

    private static Instant date(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
