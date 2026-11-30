package ma.ensat.hirelink.service.external;

import ma.ensat.hirelink.service.ParsedExternalJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Alwadifa Maroc — flux RSS public. Désactivé : le site réserve tous ses droits ; il propose seulement
 * un bandeau (iframe) d'annonces pour les sites tiers. Activation après accord écrit de l'éditeur.
 */
@Component
public class AlwadifaFeedConnector extends ListingOnlyFeedConnector {

    public static final String SOURCE = "ALWADIFA";

    public AlwadifaFeedConnector(
            @Value("${hirelink.external-jobs.alwadifa.enabled:false}") boolean enabled,
            @Value("${hirelink.external-jobs.alwadifa.feed:https://alwadifa-maroc.com/rss}") String feed) {
        super(enabled, feed);
    }

    @Override public String sourceCode() { return SOURCE; }
    @Override public String label() { return "Alwadifa Maroc"; }
    @Override public String homeUrl() { return "https://alwadifa-maroc.com"; }
    @Override protected String accept() { return "application/rss+xml, text/xml"; }

    @Override
    public List<ParsedExternalJob> parse(String body) throws Exception {
        List<ParsedExternalJob> out = new ArrayList<>();
        for (RssFeeds.Item it : RssFeeds.items(body)) {
            String link = it.link();
            if (it.title() == null || link == null || !link.startsWith("https://alwadifa-maroc.com/offre/show/id/")) continue;
            // Titre : « Employeur: intitulé, date limite ».
            String title = it.title();
            String employer = null;
            int colon = title.indexOf(':');
            if (colon > 0 && colon < 120) {
                employer = title.substring(0, colon).trim();
                title = title.substring(colon + 1).trim();
            }
            boolean competition = title.contains("مباراة") || title.contains("مباريات");
            out.add(new ParsedExternalJob(
                    clip(link, 160), clip(title, 200), clip(employer == null ? "Employeur (voir l'annonce)" : employer, 200),
                    link, link, "Maroc", null, listingNote(label()), null, null, null, it.pubDate(), null,
                    "MA", "ONSITE", competition ? "PUBLIC_COMPETITION" : "JOB", "MOROCCO", "NOT_APPLICABLE", null));
        }
        return out;
    }
}
