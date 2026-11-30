package ma.ensat.hirelink.service.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.service.ParsedExternalJob;
import ma.ensat.hirelink.service.TextMatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Import persistant de l'API publique Himalayas (https://himalayas.app/api).
 *
 * Conditions d'utilisation de l'API (himalayas.app/terms, section « Terms and Conditions for API Users ») :
 * le bouton Postuler utilise {@code applicationLink} sans modification, chaque offre affiche Himalayas
 * comme source avec un lien vers l'annonce Himalayas, les offres ne sont redistribuées à aucun tiers
 * (pas de flux ni de données structurées JobPosting), les réponses sont mises en cache et les offres
 * expirées sont retirées.
 *
 * Deux lectures, fusionnées et dédoublonnées par identifiant d'annonce :
 * 1. la recherche par pays ({@code /jobs/api/search?country=MA}), 20 offres par page, toutes ouvertes
 *    aux candidats de ce pays (liste de pays autorisés vide = monde entier, ou liste incluant le pays) ;
 * 2. les pages les plus récentes du flux général ({@code /jobs/api}, pagination par curseur), dont les
 *    restrictions géographiques sont conservées : une offre réservée aux États-Unis n'est jamais
 *    présentée comme accessible depuis le Maroc.
 */
@Component
public class HimalayasJobConnector implements ExternalJobConnector {

    public static final String SOURCE = "HIMALAYAS";
    private static final Logger log = LoggerFactory.getLogger(HimalayasJobConnector.class);
    private static final String USER_AGENT = "HireLink/1.0 (job-discovery; educational; +https://github.com/anadouae/HireLink)";
    private static final Pattern TAGS = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final boolean enabled;
    private final String searchApi;
    private final String browseApi;
    private final List<String> countries;
    private final int maxSearchPages;
    private final int browsePages;
    private final long requestIntervalMs;
    private final String apiKey;

    /** Vrai si la dernière lecture a parcouru toutes les pages prévues (aucun 429 ni coupure). */
    private volatile boolean lastFetchComplete;

    /**
     * Point de reprise de la recherche par pays après une lecture interrompue (429) : le cycle suivant
     * repart de cette page au lieu de relire les premières, ce qui couvre toutes les pages en quelques
     * cycles sans dépasser la limite de requêtes. Conservé en mémoire (un redémarrage repart de la page 1).
     */
    private int resumeCountryIndex = 0;
    private int resumeSearchPage = 1;

    public HimalayasJobConnector(
            @Value("${hirelink.external-jobs.himalayas.enabled:false}") boolean enabled,
            @Value("${hirelink.external-jobs.himalayas.search-api:https://himalayas.app/jobs/api/search}") String searchApi,
            @Value("${hirelink.external-jobs.himalayas.browse-api:https://himalayas.app/jobs/api}") String browseApi,
            @Value("${hirelink.external-jobs.himalayas.countries:MA}") String countries,
            @Value("${hirelink.external-jobs.himalayas.max-search-pages:120}") int maxSearchPages,
            @Value("${hirelink.external-jobs.himalayas.browse-pages:5}") int browsePages,
            @Value("${hirelink.external-jobs.himalayas.request-interval-ms:1500}") long requestIntervalMs,
            @Value("${hirelink.external-jobs.himalayas.api-key:}") String apiKey) {
        this.enabled = enabled;
        this.searchApi = trimSlash(searchApi);
        this.browseApi = trimSlash(browseApi);
        List<String> cc = new ArrayList<>();
        for (String c : (countries == null ? "" : countries).split(",")) {
            String t = c.trim().toUpperCase(Locale.ROOT);
            if (t.length() == 2) cc.add(t);
        }
        this.countries = List.copyOf(cc);
        this.maxSearchPages = Math.max(0, Math.min(500, maxSearchPages));
        this.browsePages = Math.max(0, Math.min(50, browsePages));
        this.requestIntervalMs = Math.max(0, requestIntervalMs);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    @Override public String sourceCode() { return SOURCE; }
    @Override public String label() { return "Himalayas"; }
    @Override public String homeUrl() { return "https://himalayas.app"; }
    @Override public boolean providerEnabled() { return enabled; }

    public boolean lastFetchComplete() { return lastFetchComplete; }

    /** Vrai si la dernière lecture a été interrompue et qu'une reprise est prévue. */
    public boolean resumePending() { return resumeCountryIndex > 0 || resumeSearchPage > 1; }

    @Override
    public synchronized List<ParsedExternalJob> fetchNormalized() {
        if (!enabled) throw new IllegalStateException("Himalayas est désactivé.");
        Map<String, ParsedExternalJob> byId = new LinkedHashMap<>();
        boolean complete = true;
        boolean first = true;
        // 1) Recherche par pays : offres réellement ouvertes aux candidats du pays.
        int startCountry = Math.min(resumeCountryIndex, Math.max(0, countries.size() - 1));
        int startPage = resumeSearchPage;
        if (startCountry > 0 || startPage > 1) {
            log.info("Himalayas : reprise de la recherche à la page {} ({}).", startPage,
                    countries.isEmpty() ? "-" : countries.get(startCountry));
        }
        resumeCountryIndex = 0;
        resumeSearchPage = 1;
        searchLoop:
        for (int ci = startCountry; ci < countries.size(); ci++) {
            String country = countries.get(ci);
            for (int page = (ci == startCountry ? startPage : 1); page <= maxSearchPages; page++) {
                if (!first) pause();
                first = false;
                String url = searchApi + "?country=" + enc(country) + "&page=" + page;
                JsonNode root = read(url);
                if (root == null) {
                    complete = false;
                    resumeCountryIndex = ci;
                    resumeSearchPage = page;
                    break searchLoop;
                }
                JsonNode jobs = root.path("jobs");
                if (!jobs.isArray() || jobs.isEmpty()) break;
                for (JsonNode n : jobs) {
                    ParsedExternalJob job = toJob(n, country);
                    if (job != null) byId.putIfAbsent(job.externalId(), job);
                }
                int total = root.path("totalCount").asInt(0);
                int limit = Math.max(1, root.path("limit").asInt(20));
                if (total > 0 && page * limit >= total) break;
            }
        }
        // 2) Flux général : dernières offres, restrictions géographiques conservées telles quelles.
        String cursor = null;
        for (int page = 0; complete && page < browsePages; page++) {
            if (!first) pause();
            first = false;
            String url = browseApi + "?limit=20" + (cursor == null ? "" : "&cursor=" + enc(cursor));
            JsonNode root = read(url);
            if (root == null) { complete = false; break; }
            JsonNode jobs = root.path("jobs");
            if (!jobs.isArray() || jobs.isEmpty()) break;
            for (JsonNode n : jobs) {
                ParsedExternalJob job = toJob(n, null);
                if (job != null) byId.putIfAbsent(job.externalId(), job);
            }
            cursor = text(root, "nextCursor");
            if (cursor == null) break;
        }
        lastFetchComplete = complete;
        if (byId.isEmpty() && !complete) {
            throw new IllegalStateException("Himalayas est momentanément indisponible.");
        }
        log.info("Himalayas : {} offres lues (lecture {})", byId.size(), complete ? "complète" : "partielle");
        return List.copyOf(byId.values());
    }

    @Override
    public List<ParsedExternalJob> fetchNormalized(String boardKey) {
        if (boardKey != null && !boardKey.isBlank()) {
            throw new IllegalArgumentException("Himalayas ne possède pas de boards ATS.");
        }
        return fetchNormalized();
    }

    /**
     * Normalise une annonce. {@code searchedCountry} non nul : l'annonce provient de la recherche par pays,
     * donc Himalayas la déclare ouverte à ce pays ; la liste de restrictions est tout de même revérifiée.
     */
    ParsedExternalJob toJob(JsonNode n, String searchedCountry) {
        String title = text(n, "title");
        String page = deep(text(n, "guid"));
        String apply = deep(text(n, "applicationLink"));
        if (title == null || page == null) return null;
        if (apply == null) apply = page;
        String company = text(n, "companyName");
        if (company == null) return null;

        List<String> allowed = new ArrayList<>();
        JsonNode restrictions = n.path("locationRestrictions");
        if (restrictions.isArray()) {
            for (JsonNode r : restrictions) {
                String s = r.isTextual() ? r.asText() : text(r, "name");
                if (s != null && !s.isBlank()) allowed.add(s.trim());
            }
        }
        Geo geo = geography(allowed, searchedCountry);

        LocalDate expiry = epochDate(n.path("expiryDate"));
        Instant published = epochInstant(n.path("pubDate"));
        String tz = timezones(n.path("timezoneRestrictions"));
        String location = geo.label + (tz == null ? "" : " · fuseaux " + tz);

        StringBuilder desc = new StringBuilder();
        String excerpt = text(n, "excerpt");
        if (excerpt != null) desc.append(clean(excerpt)).append("\n\n");
        desc.append(geo.detail).append('\n');
        if (tz != null) desc.append("Fuseaux horaires demandés : ").append(tz).append(".\n");
        String salary = salaryLine(n);
        if (salary != null) desc.append(salary).append('\n');
        String seniority = joinArray(n.path("seniority"));
        if (seniority != null) desc.append("Niveau : ").append(seniority).append(".\n");
        desc.append("Source : Himalayas (himalayas.app). Détails et candidature sur Himalayas.");

        String skills = joinArray(n.path("categories"));
        String employment = text(n, "employmentType");
        return new ParsedExternalJob(
                externalIdOf(page),
                clip(title, 200),
                clip(company, 200),
                page,
                apply,
                clip(location, 160),
                employment == null ? null : clip(employment, 60),
                desc.toString(),
                skills == null ? null : clip(skills.replace('-', ' '), 500),
                null,
                null,
                published,
                null,
                geo.countryCode,
                "REMOTE",
                "JOB",
                "REMOTE",
                geo.eligibility,
                expiry
        );
    }

    private record Geo(String countryCode, String eligibility, String label, String detail) {}

    /** Vérifie les restrictions géographiques déclarées par l'employeur. */
    private Geo geography(List<String> allowed, String searchedCountry) {
        boolean moroccoListed = allowed.stream().anyMatch(HimalayasJobConnector::isMorocco);
        if (allowed.isEmpty()) {
            if (searchedCountry != null || countries.contains("MA")) {
                return new Geo("MA", "CONFIRMED", "Télétravail · monde entier (Maroc inclus)",
                        "Télétravail ouvert dans le monde entier selon Himalayas, Maroc inclus.");
            }
            return new Geo(null, "UNKNOWN", "Télétravail · monde entier",
                    "Télétravail ouvert dans le monde entier selon Himalayas.");
        }
        String list = summarize(allowed);
        if (moroccoListed) {
            return new Geo("MA", "CONFIRMED", "Télétravail · Maroc autorisé",
                    "Pays autorisés par l'employeur : " + list + " (Maroc inclus).");
        }
        String single = allowed.size() == 1 ? isoOf(allowed.get(0)) : null;
        return new Geo(single, "RESTRICTED", "Télétravail · réservé à : " + list,
                "Réservé aux candidats résidant dans : " + list + ". Non ouvert aux candidats basés au Maroc.");
    }

    private static boolean isMorocco(String s) {
        String f = TextMatcher.fold(s);
        return f.equals("morocco") || f.equals("maroc") || f.equals("ma");
    }

    private static String summarize(List<String> names) {
        if (names.size() <= 6) return String.join(", ", names);
        return String.join(", ", names.subList(0, 6)) + " et " + (names.size() - 6) + " autres pays";
    }

    private static final Map<String, String> ISO = Map.ofEntries(
            Map.entry("united states", "US"), Map.entry("united kingdom", "GB"), Map.entry("canada", "CA"),
            Map.entry("france", "FR"), Map.entry("germany", "DE"), Map.entry("spain", "ES"),
            Map.entry("portugal", "PT"), Map.entry("italy", "IT"), Map.entry("netherlands", "NL"),
            Map.entry("belgium", "BE"), Map.entry("switzerland", "CH"), Map.entry("ireland", "IE"),
            Map.entry("australia", "AU"), Map.entry("india", "IN"), Map.entry("brazil", "BR"),
            Map.entry("mexico", "MX"), Map.entry("poland", "PL"), Map.entry("greece", "GR"),
            Map.entry("tunisia", "TN"), Map.entry("egypt", "EG"), Map.entry("south africa", "ZA"),
            Map.entry("philippines", "PH"), Map.entry("argentina", "AR"), Map.entry("colombia", "CO"),
            Map.entry("sweden", "SE"), Map.entry("romania", "RO"), Map.entry("japan", "JP"),
            Map.entry("singapore", "SG"), Map.entry("united arab emirates", "AE"), Map.entry("nigeria", "NG"),
            Map.entry("kenya", "KE"), Map.entry("pakistan", "PK"), Map.entry("turkey", "TR"));

    private static String isoOf(String name) {
        return name == null ? null : ISO.get(TextMatcher.fold(name).trim());
    }

    private static String timezones(JsonNode arr) {
        if (arr == null || !arr.isArray() || arr.isEmpty()) return null;
        List<String> out = new ArrayList<>();
        for (JsonNode t : arr) {
            if (!t.isNumber()) continue;
            double v = t.asDouble();
            String s = v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
            out.add("UTC" + (v >= 0 ? "+" : "") + s);
            if (out.size() >= 6) break;
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    /** Salaire en texte (montants dans la devise d'origine, période explicite). */
    private static String salaryLine(JsonNode n) {
        Double min = num(n.path("minSalary"));
        Double max = num(n.path("maxSalary"));
        if (min == null && max == null) return null;
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.FRANCE);
        String amount = (min != null && max != null && !min.equals(max))
                ? nf.format(Math.round(min)) + " – " + nf.format(Math.round(max))
                : nf.format(Math.round(min != null ? min : max));
        String currency = text(n, "currency");
        String period = switch (String.valueOf(text(n, "salaryPeriod")).toLowerCase(Locale.ROOT)) {
            case "annual", "yearly", "year" -> "par an";
            case "monthly", "month" -> "par mois";
            case "weekly", "week" -> "par semaine";
            case "daily", "day" -> "par jour";
            case "hourly", "hour" -> "par heure";
            default -> "période non précisée";
        };
        return "Salaire indiqué : " + amount + (currency == null ? "" : " " + currency) + " " + period + ".";
    }

    private JsonNode read(String url) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .GET();
            if (!apiKey.isEmpty()) b.header("Authorization", "Bearer " + apiKey);
            HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            int code = res.statusCode();
            if (code == 429) {
                log.warn("Himalayas : limite de requêtes atteinte, lecture arrêtée (reprise au prochain cycle).");
                return null;
            }
            if (code < 200 || code >= 300) {
                log.warn("Himalayas : HTTP {} sur {}", code, URI.create(url).getPath());
                return null;
            }
            String body = res.body();
            if (body == null || body.length() > 8_000_000) return null;
            return json.readTree(body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            log.warn("Himalayas : lecture impossible ({})", e.getClass().getSimpleName());
            return null;
        }
    }

    private void pause() {
        if (requestIntervalMs <= 0) return;
        try {
            Thread.sleep(requestIntervalMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Identifiant stable : chemin de l'annonce sur Himalayas (colonne external_id limitée à 160). */
    static String externalIdOf(String pageUrl) {
        String path = URI.create(pageUrl).getPath();
        if (path != null && !path.isBlank() && path.length() <= 160) return path;
        try {
            byte[] dig = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(pageUrl.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + java.util.HexFormat.of().formatHex(dig);
        } catch (Exception e) {
            return pageUrl.substring(0, 160);
        }
    }

    private static String deep(String url) {
        if (url == null) return null;
        String u = url.trim();
        if (!u.regionMatches(true, 0, "https://himalayas.app/", 0, 22)) return null;
        return u.length() > 500 ? null : u;
    }

    private static LocalDate epochDate(JsonNode v) {
        Instant i = epochInstant(v);
        return i == null ? null : i.atZone(ZoneId.of("Africa/Casablanca")).toLocalDate();
    }

    private static Instant epochInstant(JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) return null;
        try {
            if (v.isNumber()) {
                long s = v.asLong();
                return s > 100_000_000_000L ? Instant.ofEpochMilli(s) : Instant.ofEpochSecond(s);
            }
            String t = v.asText("").trim();
            if (t.isEmpty()) return null;
            if (t.chars().allMatch(Character::isDigit)) return Instant.ofEpochSecond(Long.parseLong(t));
            return Instant.parse(t);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Double num(JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) return null;
        if (v.isNumber()) return v.asDouble() > 0 ? v.asDouble() : null;
        try {
            double d = Double.parseDouble(v.asText("").trim());
            return d > 0 ? d : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String joinArray(JsonNode arr) {
        if (arr == null || !arr.isArray()) return null;
        List<String> out = new ArrayList<>();
        for (JsonNode t : arr) {
            String s = t.isTextual() ? t.asText() : text(t, "name");
            if (s != null && !s.isBlank()) out.add(s.trim());
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    private static String clean(String html) {
        String s = TAGS.matcher(html).replaceAll(" ");
        s = s.replace("&amp;", "&").replace("&nbsp;", " ").replace("&#39;", "'").replace("&quot;", "\"");
        return clip(SPACES.matcher(s).replaceAll(" ").trim(), 600);
    }

    private static String text(JsonNode n, String field) {
        if (n == null) return null;
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) return null;
        String s = v.asText("").trim();
        return s.isEmpty() ? null : s;
    }

    private static String clip(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String trimSlash(String s) {
        String t = s == null ? "" : s.trim();
        return t.endsWith("/") ? t.substring(0, t.length() - 1) : t;
    }
}
