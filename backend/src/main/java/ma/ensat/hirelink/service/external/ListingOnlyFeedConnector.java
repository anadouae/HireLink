package ma.ensat.hirelink.service.external;

import ma.ensat.hirelink.service.ParsedExternalJob;
import ma.ensat.hirelink.service.web.WebJobHttp;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Référencement minimal d'un flux public : intitulé, employeur, lieu, date et lien vers l'annonce
 * d'origine. Aucune description n'est copiée ; la consultation et la candidature se font sur le site source.
 *
 * Ces connecteurs restent désactivés tant que l'éditeur du site n'a pas donné son accord écrit
 * (propriété {@code hirelink.external-jobs.<source>.enabled=false} par défaut).
 */
public abstract class ListingOnlyFeedConnector implements ExternalJobConnector {

    private static final Duration MIN_REQUEST_INTERVAL = Duration.ofMinutes(10);

    private final boolean enabled;
    private final String feedUrl;
    private Instant lastRequestAt;
    private List<ParsedExternalJob> cached = List.of();

    protected ListingOnlyFeedConnector(boolean enabled, String feedUrl) {
        this.enabled = enabled;
        this.feedUrl = feedUrl;
    }

    @Override public boolean providerEnabled() { return enabled; }

    protected String feedUrl() { return feedUrl; }

    @Override
    public synchronized List<ParsedExternalJob> fetchNormalized() {
        if (!enabled) {
            throw new IllegalStateException(label() + " est désactivé : autorisation écrite de l'éditeur requise.");
        }
        Instant now = Instant.now();
        if (lastRequestAt != null && Duration.between(lastRequestAt, now).compareTo(MIN_REQUEST_INTERVAL) < 0
                && !cached.isEmpty()) {
            return cached;
        }
        lastRequestAt = now;
        try {
            cached = List.copyOf(parse(WebJobHttp.getText(feedUrl, accept())));
            return cached;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(label() + " est indisponible.", e);
        }
    }

    @Override
    public List<ParsedExternalJob> fetchNormalized(String boardKey) {
        if (boardKey != null && !boardKey.isBlank()) {
            throw new IllegalArgumentException(label() + " ne possède pas de boards ATS.");
        }
        return fetchNormalized();
    }

    protected abstract String accept();

    /** Analyse le flux brut ; ne conserve que les champs autorisés. Visible pour les tests. */
    public abstract List<ParsedExternalJob> parse(String body) throws Exception;

    protected static String listingNote(String label) {
        return "Annonce référencée depuis " + label
                + " (intitulé, employeur, lieu et date). Détails et candidature sur le site d'origine.";
    }

    protected static String clip(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() <= max ? t : t.substring(0, max);
    }
}
