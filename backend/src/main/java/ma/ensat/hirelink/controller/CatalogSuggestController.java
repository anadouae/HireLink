package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.ContractType;
import ma.ensat.hirelink.service.CompanySuggestService;
import ma.ensat.hirelink.service.CatalogTermService;
import ma.ensat.hirelink.service.JobSearchLexicon;
import ma.ensat.hirelink.service.PlaceCatalogService;
import ma.ensat.hirelink.service.TextMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Suggestions d'entreprises, de métiers, lieux, nationalités, écoles, contrats, modes de travail et niveaux.
 * Classement local par pertinence (insensible aux accents et tolérant aux fautes) ;
 * les compétences sont servies par {@code /api/v1/skills}.
 */
@RestController
@RequestMapping("/api/v1/catalog")
@Tag(name = "Catalogue — suggestions", description = "Suggestions de termes et de métiers.")
public class CatalogSuggestController {

    private static final int LIMIT = 24;
    private static final int LIMIT_RESULTS = 8;
    private static final List<String> LANGUAGES = List.of(
            "Français", "Anglais", "Arabe", "Espagnol", "Allemand", "Amazigh", "Portugais",
            "Italien", "Néerlandais", "Chinois", "Japonais", "Coréen", "Turc", "Hindi"
    );
    private static final List<String> SKILLS = List.of(
            "Java", "Spring Boot", "JavaScript", "TypeScript", "React", "React Native", "Angular",
            "Vue.js", "Node.js", "Python", "Docker", "Kubernetes", "Git", "GitHub", "GitLab",
            "CI/CD", "DevOps", "MLOps", "MySQL", "PostgreSQL", "MongoDB", "REST", "API testing",
            "Selenium", "JUnit", "Postman", "Cypress", "Linux", "AWS", "Azure", "Intelligence artificielle"
    );

    private static final List<String> JOBS = List.of(
            "Développeur Java junior", "Développeur Java confirmé", "Développeur full-stack",
            "Développeur frontend", "Développeur backend", "Développeur mobile", "Développeur Python",
            "Ingénieur logiciel", "Ingénieur DevOps", "Ingénieur data", "Ingénieur cybersécurité",
            "Data analyst", "Data engineer", "Data scientist", "Product manager", "Product owner",
            "UX designer", "UI designer", "QA engineer", "Testeur logiciel", "Scrum master",
            "Chef de projet digital", "Chef de projet SI", "Chargé de recrutement", "Responsable RH",
            "Business analyst", "Consultant SAP", "Administrateur systèmes", "Administrateur réseau",
            "Comptable", "Contrôleur de gestion", "Auditeur interne", "Commercial B2B",
            "Chargé de marketing digital", "Community manager", "Responsable communication",
            "Juriste d'entreprise", "Assistant juridique", "Avocat collaborateur",
            "Stagiaire développement", "Alternant data", "Lead développeur", "Architecte logiciel",
            "Technicien support", "Technicien de maintenance", "Responsable logistique",
            "Acheteur", "Assistant administratif", "Assistant de direction", "Secrétaire de direction",
            "Infirmier", "Aide-soignant", "Pharmacien", "Enseignant", "Formateur",
            "Graphiste", "Motion designer", "Rédacteur web", "Chargé de clientèle",
            "Conseiller bancaire", "Analyste crédit", "Responsable paie", "Gestionnaire de paie"
    );
    private static final List<String> SCHOOLS = List.of(
            "ENSA Tétouan", "ENSA Tanger", "ENSA Agadir", "ENSA Fès", "ENSA Kénitra", "ENSA Marrakech",
            "ENCG Casablanca", "ENCG Tanger", "ENCG Settat", "EMI", "ENSIAS", "EHTP", "INPT", "ENSEM",
            "ENSAM Casablanca", "FST Tanger", "FST Mohammedia", "FSJES", "ISCAE", "HEM", "ESCA", "UIR",
            "UM6P", "Al Akhawayn", "Université Hassan II", "Université Mohammed V", "EST Casablanca"
    );
    private static final List<String> CONTRACTS = ContractType.PREFERENCES;
    private static final List<String> MODES = List.of("Télétravail", "Sur site", "Hybride", "Indifférent");
    private static final List<String> AVAILABILITIES = List.of(
            "Immédiate", "Dans 1 mois", "Dans 2 mois", "Dans 3 mois",
            "Sous 15 jours", "Partiellement disponible", "Pas disponible"
    );
    private static final List<String> DOMAINS = List.of(
            "Informatique", "Ingénierie", "Ingénierie logicielle", "Génie logiciel", "Réseaux et télécoms",
            "Systèmes d'information", "Développement web", "Développement mobile", "Intelligence artificielle",
            "Cybersécurité", "Data / IA", "Data science", "Analyse de données", "Cloud computing",
            "Génie civil", "Génie industriel", "Génie électrique", "Génie mécanique", "Génie des procédés",
            "Finance", "Comptabilité", "Marketing", "Commerce", "Management", "Ressources humaines",
            "Droit", "Économie", "Architecture", "Design", "Médecine", "Pharmacie", "Biologie",
            "Chimie", "Mathématiques", "Physique", "Langues", "Communication", "Logistique", "Autre"
    );


    /** {@code icon} : URL de logo (école / contrat) ; {@code flag} : emoji drapeau (lieu, nationalité, écoles MA). */
    public record Suggestion(String label, String flag, String country, String icon) {
        public Suggestion(String label, String flag, String country) {
            this(label, flag, country, "");
        }
    }

    /** Lieu du catalogue, avec son drapeau : le frontend s'en sert pour afficher un drapeau devant toute localisation. */
    public record PlaceDto(String city, String country, String flag) {}

    private static final Map<String, String> SCHOOL_DOMAINS = Map.ofEntries(
            Map.entry("ENSA Tétouan", "ensatetouan.ac.ma"),
            Map.entry("ENSA Tanger", "ensat.ac.ma"),
            Map.entry("ENSA Agadir", "ensa-agadir.ac.ma"),
            Map.entry("ENSA Fès", "ensaf.ac.ma"),
            Map.entry("ENSA Kénitra", "ensak.uit.ac.ma"),
            Map.entry("ENSA Marrakech", "ensa.ac.ma"),
            Map.entry("ENCG Casablanca", "encgcasa.ma"),
            Map.entry("ENCG Tanger", "encgt.ma"),
            Map.entry("ENCG Settat", "encg-settat.ma"),
            Map.entry("EMI", "emi.ac.ma"),
            Map.entry("ENSIAS", "ensias.um5.ac.ma"),
            Map.entry("EHTP", "ehtp.ac.ma"),
            Map.entry("INPT", "inpt.ac.ma"),
            Map.entry("ENSEM", "ensem.ac.ma"),
            Map.entry("ENSAM Casablanca", "ensam-casa.ma"),
            Map.entry("FST Tanger", "fstt.ac.ma"),
            Map.entry("FST Mohammedia", "fstm.ac.ma"),
            Map.entry("ISCAE", "iscae.ma"),
            Map.entry("HEM", "hem.ac.ma"),
            Map.entry("ESCA", "esca.ac.ma"),
            Map.entry("UIR", "uir.ac.ma"),
            Map.entry("UM6P", "um6p.ma"),
            Map.entry("Al Akhawayn", "aui.ma"),
            Map.entry("Université Hassan II", "univh2c.ma"),
            Map.entry("Université Mohammed V", "um5.ac.ma"),
            Map.entry("EST Casablanca", "est-uh2c.ac.ma")
    );

    private final TextMatcher matcher;
    private final PlaceCatalogService places;
    private final CompanySuggestService companies;
    private final JobSearchLexicon lexicon;
    private final CatalogTermService catalogTerms;
    public CatalogSuggestController(TextMatcher matcher, PlaceCatalogService places, CompanySuggestService companies,
                                    JobSearchLexicon lexicon, CatalogTermService catalogTerms) {
        this.matcher = matcher;
        this.places = places;
        this.companies = companies;
        this.lexicon = lexicon;
        this.catalogTerms = catalogTerms;
    }

    @Operation(summary = "Suggest")
    @GetMapping("/suggest")
    public List<Suggestion> suggest(
            @RequestParam(defaultValue = "job") String kind,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) String country,
            @RequestParam(required = false) String context
    ) {
        String query = q.trim();
        String normalizedKind = kind.toLowerCase(Locale.ROOT);
        String catalogKind = switch (normalizedKind) {
            case "company", "place", "city", "country", "nationality", "school", "contract",
                    "mode", "availability", "domain", "language", "skill", "job" -> normalizedKind;
            default -> "job";
        };
        List<Suggestion> fixed = switch (catalogKind) {
            // Noms d'entreprises uniquement (jamais de titres d'offres), 2 caractères minimum, 8 au plus.
            case "company" -> companies.suggest(query, context).stream()
                    .map(name -> new Suggestion(name, "", "")).toList();
            case "place" -> places.search(query, country, LIMIT_RESULTS).stream()
                    .map(p -> new Suggestion(p.label(), p.flag(), p.city().isEmpty() ? "" : p.country())).toList();
            case "city" -> places.searchCities(query, country, LIMIT_RESULTS).stream()
                    .map(p -> new Suggestion(p.city(), p.flag(), p.country())).toList();
            case "country" -> places.search(query, null, LIMIT_RESULTS).stream()
                    .filter(p -> p.city().isEmpty())
                    .map(p -> new Suggestion(p.country(), p.flag(), p.country())).toList();
            case "nationality" -> places.nationalities(query, LIMIT_RESULTS).stream()
                    .map(n -> new Suggestion(n.label(), n.flag(), n.country())).toList();
            case "school" -> rankSchools(query);
            case "contract" -> rank(CONTRACTS, query, "Contrat");
            case "mode" -> rank(MODES, query, "Mode");
            case "availability" -> rank(AVAILABILITIES, query, "Disponibilité");
            case "domain" -> rank(DOMAINS, query, "Domaine");
            case "language" -> rank(LANGUAGES, query, "Langue");
            case "skill" -> rank(SKILLS, query, "Compétence");
            default -> jobs(query);
        };
        if ("company".equals(catalogKind)) return fixed;
        List<Suggestion> merged = new ArrayList<>(fixed);
        for (Map<String, Object> row : catalogTerms.approved(catalogKind)) {
            Object value = row.get("label");
            if (value == null) continue;
            String label = value.toString();
            if (TextMatcher.fold(query).isEmpty() || matcher.score(query, label) > 0) {
                merged.add(new Suggestion(label, "", "Valeur validée"));
            }
        }
        return merged.stream()
                .collect(java.util.stream.Collectors.toMap(
                        suggestion -> TextMatcher.fold(suggestion.label()),
                        suggestion -> suggestion,
                        (first, ignored) -> first,
                        java.util.LinkedHashMap::new))
                .values().stream()
                .sorted(Comparator.comparingDouble((Suggestion s) -> aliasScore(query, s.label())).reversed())
                .limit(LIMIT_RESULTS)
                .toList();
    }

    /**
     * Lieux du catalogue. Sans filtre : liste complète (cache drapeaux FE).
     * Avec {@code q} et/ou {@code country} : suggestions filtrées (villes non vides si pays fourni).
     */
    @Operation(summary = "All places")
    @GetMapping("/places")
    public List<PlaceDto> allPlaces(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String country
    ) {
        boolean filtered = (q != null && !q.isBlank()) || (country != null && !country.isBlank());
        if (!filtered) {
            return places.all().stream().map(p -> new PlaceDto(p.city(), p.country(), p.flag())).toList();
        }
        // Autocomplétion lieu : villes uniquement (pas d'entrées pays vides).
        return places.searchCities(q == null ? "" : q, country, LIMIT).stream()
                .map(p -> new PlaceDto(p.city(), p.country(), p.flag()))
                .toList();
    }

    private List<Suggestion> jobs(String query) {
        return rank(JOBS, query);
    }

    private List<Suggestion> rank(List<String> items, String query) {
        return rank(items, query, "Suggestion");
    }

    private List<Suggestion> rank(List<String> items, String query, String category) {
        if (TextMatcher.fold(query).isEmpty()) {
            return items.stream().limit(LIMIT_RESULTS).map(i -> new Suggestion(i, "", category)).toList();
        }
        record Hit(String label, double score) {}
        return new ArrayList<>(items.stream()
                .map(i -> new Hit(i, aliasScore(query, i)))
                .filter(h -> h.score() > 0)
                .sorted(Comparator.comparingDouble(Hit::score).reversed())
                .limit(LIMIT_RESULTS)
                .map(h -> new Suggestion(h.label(), "", category))
                .toList());
    }

    private double aliasScore(String query, String label) {
        return Math.max(matcher.score(query, label), lexicon.expand(query).stream()
                .mapToDouble(alias -> matcher.score(alias, label))
                .max()
                .orElse(0));
    }

    private List<Suggestion> rankSchools(String query) {
        List<String> items = SCHOOLS;
        List<String> picked;
        if (TextMatcher.fold(query).isEmpty()) {
            picked = items.stream().limit(LIMIT).toList();
        } else {
            record Hit(String label, double score) {}
            picked = items.stream()
                    .map(i -> new Hit(i, matcher.score(query, i)))
                    .filter(h -> h.score() > 0)
                    .sorted(Comparator.comparingDouble(Hit::score).reversed())
                    .limit(LIMIT)
                    .map(Hit::label)
                    .toList();
        }
        return picked.stream().map(label -> {
            String domain = SCHOOL_DOMAINS.getOrDefault(label, "");
            String icon = domain.isBlank() ? "" : "https://www.google.com/s2/favicons?domain=" + domain + "&sz=64";
            return new Suggestion(label, "🇲🇦", "Maroc", icon);
        }).toList();
    }

}
