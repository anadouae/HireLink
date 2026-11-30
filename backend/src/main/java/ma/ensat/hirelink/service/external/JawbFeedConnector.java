package ma.ensat.hirelink.service.external;

import ma.ensat.hirelink.service.ParsedExternalJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Jawb.ma — flux RSS public (50 dernières annonces). Désactivé : les CGU de Jawb.ma (section 6)
 * interdisent toute reproduction ou diffusion sans autorisation ; activation après accord écrit.
 */
@Component
public class JawbFeedConnector extends ListingOnlyFeedConnector {

    public static final String SOURCE = "JAWB";

    public JawbFeedConnector(
            @Value("${hirelink.external-jobs.jawb.enabled:false}") boolean enabled,
            @Value("${hirelink.external-jobs.jawb.feed:https://jawb.ma/rss.xml}") String feed) {
        super(enabled, feed);
    }

    @Override public String sourceCode() { return SOURCE; }
    @Override public String label() { return "Jawb.ma"; }
    @Override public String homeUrl() { return "https://jawb.ma"; }
    @Override protected String accept() { return "application/rss+xml, application/xml"; }

    @Override
    public List<ParsedExternalJob> parse(String body) throws Exception {
        List<ParsedExternalJob> out = new ArrayList<>();
        for (RssFeeds.Item it : RssFeeds.items(body)) {
            String link = it.link();
            if (it.title() == null || link == null || !link.startsWith("https://jawb.ma/")) continue;
            // Titre : « Intitulé — Ville - Employeur » ; catégories : secteur, ville, contrat.
            String title = it.title();
            String employer = null;
            int dash = title.lastIndexOf(" - ");
            if (dash > 0) {
                employer = title.substring(dash + 3).trim();
                title = title.substring(0, dash).trim();
            }
            String city = it.categories().size() >= 2 ? it.categories().get(1) : null;
            int em = title.lastIndexOf(" — ");
            if (em > 0) {
                if (city == null) city = title.substring(em + 3).trim();
                title = title.substring(0, em).trim();
            }
            String contract = it.categories().size() >= 3 ? it.categories().get(2) : null;
            out.add(new ParsedExternalJob(
                    clip(link, 160), clip(title, 200), clip(employer == null ? "Employeur (voir l'annonce)" : employer, 200),
                    link, link, clip(city == null ? "Maroc" : city + ", Maroc", 160), clip(contract, 60),
                    listingNote(label()), null, null, null, it.pubDate(), null,
                    "MA", null, "JOB", "MOROCCO", "NOT_APPLICABLE", null));
        }
        return out;
    }
}
