package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Correspondance candidat-expert, calculée côté serveur et déterministe (score entier de 0 à 100) :
 * domaine (principal 40, secondaire 25), compétences en commun (30), pack recherché (10), note bayésienne (10)
 * et disponibilités sous 14 jours (10). Le score est ramené sur 100 selon les critères disponibles.
 */
@Service
public class ExpertMatchingService {

    static final int W_DOMAIN = 40, W_SECONDARY = 25, W_SKILLS = 30, W_PACK = 10, W_RATING = 10, W_SLOTS = 10;
    /** Note a priori et poids de la moyenne bayésienne. */
    static final double PRIOR_MEAN = 3.5, PRIOR_WEIGHT = 3;
    /** Compétences en commun donnant le maximum du critère, et créneaux libres donnant le maximum de disponibilité. */
    static final int SKILLS_FULL = 3, SLOTS_FULL = 3;
    public static final int AVAILABILITY_DAYS = 14;

    public record CandidateSignals(Set<String> sectors, Set<String> skills, String packCode) {}

    public record ExpertSignals(String mainSector, Set<String> secondarySectors, Set<String> skills,
                                Set<String> packCodes, Double ratingAverage, int ratingCount, int freeSlots) {}

    public record Result(int score, List<String> reasons) {}

    private final ApplicationRepository applications;
    private final PrepReservationRepository reservations;

    public ExpertMatchingService(ApplicationRepository applications, PrepReservationRepository reservations) {
        this.applications = applications;
        this.reservations = reservations;
    }

    /* ---------------- calcul ---------------- */

    public static Result score(CandidateSignals c, ExpertSignals e) {
        double points = 0;
        int max = 0;
        List<String> reasons = new ArrayList<>();
        Set<String> sectors = c.sectors() == null ? Set.of() : c.sectors();
        if (!sectors.isEmpty()) {
            max += W_DOMAIN;
            if (e.mainSector() != null && sectors.contains(e.mainSector())) {
                points += W_DOMAIN;
                reasons.add("Même domaine : " + sectorLabel(e.mainSector()));
            } else {
                Optional<String> common = (e.secondarySectors() == null ? Set.<String>of() : e.secondarySectors())
                        .stream().filter(sectors::contains).findFirst();
                if (common.isPresent()) {
                    points += W_SECONDARY;
                    reasons.add("Domaine proche : " + sectorLabel(common.get()));
                }
            }
        }
        Set<String> wanted = normSet(c.skills());
        if (!wanted.isEmpty()) {
            max += W_SKILLS;
            Set<String> mine = normSet(e.skills());
            int common = (int) wanted.stream().filter(mine::contains).count();
            points += W_SKILLS * Math.min(1.0, common / (double) SKILLS_FULL);
            if (common > 0) reasons.add(common + (common == 1 ? " compétence en commun" : " compétences en commun"));
        }
        if (c.packCode() != null && !c.packCode().isBlank()) {
            max += W_PACK;
            if (e.packCodes() != null && e.packCodes().contains(c.packCode())) {
                points += W_PACK;
                reasons.add("Propose le pack " + ExpertService.DOMAINS.getOrDefault(c.packCode(), c.packCode()));
            }
        }
        max += W_RATING;
        double bayes = bayesian(e.ratingAverage(), e.ratingCount());
        points += W_RATING * (bayes - 1) / 4.0;
        if (e.ratingCount() > 0 && e.ratingAverage() != null && e.ratingAverage() >= 4) {
            reasons.add(String.format(Locale.FRANCE, "Très bien noté : %.1f / 5 (%d avis)", e.ratingAverage(), e.ratingCount()));
        }
        max += W_SLOTS;
        points += W_SLOTS * Math.min(1.0, Math.max(0, e.freeSlots()) / (double) SLOTS_FULL);
        if (e.freeSlots() > 0) {
            reasons.add(e.freeSlots() == 1 ? "1 créneau libre sous 14 jours" : e.freeSlots() + " créneaux libres sous 14 jours");
        }
        int score = (int) Math.round(100.0 * points / max);
        return new Result(Math.max(0, Math.min(100, score)), List.copyOf(reasons));
    }

    /** Moyenne bayésienne : (C × m + somme des notes) / (C + n). */
    static double bayesian(Double average, int count) {
        if (average == null || count <= 0) return PRIOR_MEAN;
        return (PRIOR_WEIGHT * PRIOR_MEAN + average * count) / (PRIOR_WEIGHT + count);
    }

    /* ---------------- signaux du candidat ---------------- */

    @Transactional(readOnly = true)
    public CandidateSignals forCandidate(User u, String packCode) {
        StringBuilder text = new StringBuilder();
        append(text, u.getEducationDomain());
        append(text, u.getSoughtRoles());
        append(text, u.getJobTitle());
        Set<String> skills = new LinkedHashSet<>(splitSkills(u.getSkills()));
        for (Application a : applications.findByCandidateId(u.getId())) {
            JobOffer o = a.getJobOffer();
            if (o == null) continue;
            append(text, o.getTitle());
            if (o.getOrganization() != null) append(text, o.getOrganization().getSector());
            skills.addAll(splitSkills(o.getRequiredSkills()));
            skills.addAll(splitSkills(o.getNiceToHaveSkills()));
        }
        String pack = packCode == null || packCode.isBlank() ? null : packCode.trim().toUpperCase(Locale.ROOT);
        if (pack == null) {
            pack = reservations.findByCandidateIdOrderByCreatedAtDesc(u.getId()).stream()
                    .filter(r -> !"CANCELLED".equals(r.getStatus()) && !"COMPLETED".equals(r.getStatus()))
                    .map(PrepReservation::getPack).filter(Objects::nonNull).map(p -> p.getCode())
                    .findFirst().orElse(null);
        }
        return new CandidateSignals(sectorsOf(text.toString()), skills, pack);
    }

    /** Domaines reconnus dans un texte libre (formation, postes recherchés, intitulés d'offres). */
    public static Set<String> sectorsOf(String raw) {
        String t = " " + norm(raw) + " ";
        Set<String> out = new LinkedHashSet<>();
        KEYWORDS.forEach((sector, p) -> { if (p.matcher(t).find()) out.add(sector); });
        return out;
    }

    static List<String> splitSkills(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split("[,;/|\\n]")).map(String::trim).filter(s -> !s.isEmpty() && s.length() <= 80).toList();
    }

    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+#.]+", " ").trim();
    }

    private static Set<String> normSet(Collection<String> values) {
        Set<String> out = new HashSet<>();
        if (values != null) values.forEach(v -> { String n = norm(v); if (!n.isEmpty()) out.add(n); });
        return out;
    }

    private static void append(StringBuilder sb, String s) {
        if (s != null && !s.isBlank()) sb.append(' ').append(s);
    }

    static String sectorLabel(String code) {
        return ExpertService.SECTORS.getOrDefault(code, code).toLowerCase(Locale.FRANCE);
    }

    /** Mots-clés par domaine (sans accents) ; « * » = début de mot. */
    private static final Map<String, Pattern> KEYWORDS = new LinkedHashMap<>();

    static {
        kw("Informatique", "informati*", "developpe*", "logiciel*", "software", "data", "donnees", "it", "reseau*", "cyber*",
                "web", "devops", "cloud", "programm*", "java", "python", "ia", "intelligence artificielle", "fullstack",
                "full stack", "frontend", "backend", "systemes d information", "genie logiciel", "technologie*", "numerique");
        kw("Finance", "financ*", "comptab*", "audit*", "banque*", "bancaire", "controle de gestion", "fiscal*",
                "assurance*", "tresor*", "credit");
        kw("Santé", "sante", "medec*", "medical*", "infirm*", "pharma*", "hopital", "clinique", "biolog*");
        kw("Commerce", "commerc*", "vente*", "vendeu*", "sales", "business developer", "achat*", "import", "export",
                "retail", "relation client", "marketing", "communication", "publicit*", "distribution");
        kw("Industrie", "industri*", "ingenier*", "genie civil", "genie industriel", "genie mecanique", "genie electrique",
                "mecani*", "electri*", "btp", "production", "maintenance", "automatisme*", "logistique", "energie*");
        kw("Services", "services", "rh", "ressources humaines", "recrut*", "talent*", "paie", "droit", "juridique*", "juriste",
                "avocat*", "conseil", "consulting", "tourisme", "hotellerie", "transport*", "immobilier");
        kw("Éducation", "enseign*", "professeur*", "education", "pedagog*", "formateur*", "tutorat");
    }

    private static void kw(String sector, String... words) {
        StringJoiner j = new StringJoiner("|");
        for (String w : words) {
            j.add(w.endsWith("*") ? Pattern.quote(w.substring(0, w.length() - 1)) + "[a-z0-9]*" : Pattern.quote(w));
        }
        KEYWORDS.put(sector, Pattern.compile("(?<![a-z0-9])(?:" + j + ")(?![a-z0-9])"));
    }
}
