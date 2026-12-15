package ma.ensat.hirelink.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.model.EducationLevel;
import ma.ensat.hirelink.model.ExperienceLevel;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.WorkMode;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Appariement local profil ↔ offre (F14).
 * <p>{@link #explain} : part des compétences demandées que le candidat possède (critère « compétences »).
 * <p>{@link #evaluate} : score de compatibilité pondéré et explicable, critère par critère — voir
 * {@code docs/SCORE_COMPATIBILITE.md}. Le score sert uniquement à trier ; il ne déclenche aucune décision.
 * Le lieu et le mode de travail sont affichés comme condition, sans entrer dans le score.
 * Les langues et formations confirmées, ainsi que l'expérience structurée, sont lues depuis le profil enregistré.
 * <p>
 * Les écritures différentes d'une même compétence sont rapprochées par le référentiel (JS = JavaScript,
 * Spring = Spring Boot, fautes de frappe légères) ; le niveau d'une langue n'intervient pas.
 * Aucune API tierce — ne consomme aucun crédit IA (R08).
 */
@Service
public class SkillMatchingService {

    public record MatchDetail(double score, List<String> covered, List<String> missing) {}

    private final SkillCatalogService catalog;
    private final ObjectMapper objectMapper;

    public SkillMatchingService(SkillCatalogService catalog, ObjectMapper objectMapper) {
        this.catalog = catalog;
        this.objectMapper = objectMapper;
    }

    /** @return score entre 0.0 et 100.0 */
    public double computeMatchScore(String candidateSkillsCsv, String requiredSkillsCsv) {
        return explain(candidateSkillsCsv, requiredSkillsCsv).score();
    }

    /** Détail vérifiable affiché au recruteur : compétences couvertes et manquantes, noms normalisés. */
    public MatchDetail explain(String candidateSkillsCsv, String requiredSkillsCsv) {
        Set<String> candidate = new HashSet<>();
        for (String raw : split(candidateSkillsCsv)) candidate.add(catalog.key(raw));
        List<String> covered = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : split(requiredSkillsCsv)) {
            if (!seen.add(catalog.key(raw))) continue;
            String name = catalog.normalise(raw);
            (candidate.contains(catalog.key(raw)) ? covered : missing).add(name);
        }
        int total = covered.size() + missing.size();
        double score = total == 0 ? 0.0 : Math.round(10000.0 * covered.size() / total) / 100.0;
        return new MatchDetail(score, covered, missing);
    }


    // —— Score de compatibilité pondéré ——

    /**
     * Poids par défaut (total 100). Un critère que l'offre ne précise pas est retiré et les autres sont renormalisés.
     * Les compétences appréciées donnent un bonus de 0 à {@link #W_NICE_BONUS} points, ajouté après
     * renormalisation ; le total ne dépasse jamais 100.
     */
    public static final int W_REQUIRED = 70, W_EXPERIENCE = 15, W_LANGUAGES = 10, W_EDUCATION = 5, W_NICE_BONUS = 10;
    /** Sous ce taux de couverture des compétences obligatoires, la catégorie affichée est au plus « Partielle ». */
    public static final double REQUIRED_HALF = 50.0;
    /** Un critère : {@code ratio} entre 0 et 1, {@code points} = contribution au total après renormalisation. */
    public record Criterion(String code, String label, int weight, boolean applicable, Double ratio, double points,
                            String detail, List<String> matched, List<String> missing) {}

    /**
     * {@code score} est un entier entre 0 et 100. {@code requiredCoverage} est la part (en %) des compétences
     * obligatoires couvertes, {@code null} si l'offre n'en précise aucune. {@code requiredCoverageBelowHalf}
     * indique que la catégorie affichée doit être limitée à « Partielle ». {@code conditions} : informations
     * affichées (lieu, mode de travail) qui ne comptent pas dans le score.
     */
    public record Compatibility(double score, Double requiredCoverage, boolean requiredCoverageBelowHalf,
                                List<Criterion> criteria, List<Criterion> conditions,
                                List<String> covered, List<String> missing, boolean profileIncomplete,
                                List<String> incompleteCriteria) {}

    /** Au moins une compétence confirmée dans le profil. Le fichier CV n'entre pas dans cette condition. */
    public boolean hasConfirmedSkills(User candidate) {
        if (candidate == null) return false;
        for (String raw : split(candidate.getSkills())) {
            if (!catalog.key(raw).isBlank()) return true;
        }
        return false;
    }

    /** Données confirmées permettant d'établir un score local, compétences comprises. */
    public boolean hasProfileData(User candidate) {
        if (candidate == null) return false;
        if (hasConfirmedSkills(candidate) || !languageText(candidate).isBlank()) return true;
        return hasRows(candidate.getProfileExperiences()) || hasRows(candidate.getProfileEducations());
    }

    /** L'offre donne au moins un critère que {@link #evaluate} sait comparer. */
    public boolean offerHasExploitableCriterion(JobOffer offer) {
        if (offer == null) return false;
        List<String> reqAll = split(offer.getRequiredSkills());
        List<String> niceAll = split(offer.getNiceToHaveSkills());
        boolean skills = reqAll.stream().anyMatch(r -> !catalog.isLanguage(r))
                || reqAll.stream().anyMatch(catalog::isLanguage)
                || niceAll.stream().anyMatch(catalog::isLanguage);
        return skills || offer.getExperienceLevel() != null || offer.getEducationLevel() != null;
    }

    /**
     * Score affichable. {@code null} si le candidat n'a aucune donnée confirmée ou si l'offre
     * n'a aucun critère comparable : l'absence de données n'est pas un score de 0 %.
     */
    public Compatibility evaluateIfAvailable(User candidate, JobOffer offer) {
        if (!hasProfileData(candidate) || !offerHasExploitableCriterion(offer)) return null;
        return evaluate(candidate, offer);
    }

    public Compatibility evaluate(User candidate, JobOffer offer) {
        String candSkills = candidateSkills(candidate);
        List<String> reqAll = split(offer.getRequiredSkills());
        List<String> niceAll = split(offer.getNiceToHaveSkills());
        List<String> req = reqAll.stream().filter(r -> !catalog.isLanguage(r)).toList();
        List<String> nice = niceAll.stream().filter(r -> !catalog.isLanguage(r)).toList();
        List<String> langs = new ArrayList<>();
        reqAll.stream().filter(catalog::isLanguage).forEach(langs::add);
        niceAll.stream().filter(catalog::isLanguage).forEach(langs::add);

        List<Criterion> raw = new ArrayList<>();
        MatchDetail r = explain(candSkills, String.join(",", req));
        raw.add(skills("REQUIRED", "Compétences obligatoires", W_REQUIRED, req, r));
        raw.add(experience(candidateRank(candidate), offer.getExperienceLevel()));
        raw.add(languages(candSkills, langs));
        raw.add(education(educationRank(candidate), offer.getEducationLevel()));

        int totalWeight = raw.stream().filter(Criterion::applicable).mapToInt(Criterion::weight).sum();
        List<Criterion> out = new ArrayList<>();
        double sum = 0;
        for (Criterion c : raw) {
            double pts = c.applicable() && totalWeight > 0 ? 100.0 * c.weight() * c.ratio() / totalWeight : 0;
            sum += pts;
            out.add(withPoints(c, pts));
        }
        MatchDetail n = explain(candSkills, String.join(",", nice));
        Criterion bonus = skills("NICE", "Compétences appréciées (bonus)", W_NICE_BONUS, nice, n);
        double bonusPts = bonus.applicable() && totalWeight > 0 ? W_NICE_BONUS * bonus.ratio() : 0;
        out.add(withPoints(bonus, bonusPts));
        double score = totalWeight == 0 ? 0 : Math.round(Math.min(100.0, sum + bonusPts));

        Double coverage = req.isEmpty() ? null : r.score();
        boolean belowHalf = coverage != null && coverage < REQUIRED_HALF;
        List<Criterion> conditions = List.of(location(candidate == null ? null : candidate.getPreferredLocations(), offer));

        List<String> covered = new ArrayList<>(r.covered());
        List<String> missing = new ArrayList<>(r.missing());
        Set<String> incomplete = new java.util.LinkedHashSet<>();
        if (split(candidateSkills(candidate)).isEmpty() && !req.isEmpty()) incomplete.add("Compétences");
        raw.stream().filter(Criterion::applicable)
                .filter(c -> c.detail().startsWith("Profil incomplet"))
                .map(Criterion::label).forEach(incomplete::add);
        List<String> incompleteCriteria = List.copyOf(incomplete);
        return new Compatibility(score, coverage, belowHalf, out, conditions, covered, missing,
                !incompleteCriteria.isEmpty(), incompleteCriteria);
    }

    private static Criterion withPoints(Criterion c, double pts) {
        return new Criterion(c.code(), c.label(), c.weight(), c.applicable(), c.ratio(), Math.round(pts * 10) / 10.0,
                c.detail(), c.matched(), c.missing());
    }

    private static Criterion skills(String code, String label, int w, List<String> wanted, MatchDetail d) {
        if (wanted.isEmpty()) return new Criterion(code, label, w, false, null, 0, "Non précisé par l'offre", List.of(), List.of());
        double ratio = d.score() / 100.0;
        return new Criterion(code, label, w, true, ratio, 0,
                d.covered().size() + " sur " + (d.covered().size() + d.missing().size()), d.covered(), d.missing());
    }

    private static final List<String> CEFR = List.of("A1", "A2", "B1", "B2", "C1", "C2", "NATIF");

    private static int cefr(String level) {
        if (level == null) return -1;
        String l = level.trim().toUpperCase(Locale.ROOT);
        if (l.startsWith("NATI") || l.startsWith("BILING") || l.startsWith("MATERN")) return 6;
        return CEFR.indexOf(l);
    }

    private Criterion languages(String candSkills, List<String> wanted) {
        String label = "Langues";
        if (wanted.isEmpty()) return new Criterion("LANGUAGES", label, W_LANGUAGES, false, null, 0, "Non précisé par l'offre", List.of(), List.of());
        Map<String, String> mine = new HashMap<>();
        for (String s : split(candSkills)) if (catalog.isLanguage(s)) mine.put(catalog.key(s), catalog.level(s));
        double sum = 0;
        List<String> ok = new ArrayList<>(), ko = new ArrayList<>();
        for (String w : wanted) {
            String name = catalog.normalise(w);
            String key = catalog.key(w);
            if (!mine.containsKey(key)) { ko.add(name); continue; }
            int need = cefr(catalog.level(w)), have = cefr(mine.get(key));
            double v = need < 0 || have >= need ? 1.0 : have < 0 ? 0.75 : have == need - 1 ? 0.5 : 0.0;
            sum += v;
            (v >= 1.0 ? ok : ko).add(v >= 1.0 ? name : name + " — niveau du profil : " + mine.get(key));
        }
        double ratio = sum / wanted.size();
        String detail = ko.isEmpty() ? ok.size() + " sur " + wanted.size() + " au niveau demandé"
                : "Profil incomplet : " + ok.size() + " sur " + wanted.size() + " langues au niveau demandé.";
        return new Criterion("LANGUAGES", label, W_LANGUAGES, true, ratio, 0, detail, ok, ko);
    }

    /**
     * Profil et offre partagent la même échelle 0–4.
     * Les codes et libellés officiels de l'offre sont lus en premier (Débutant = JUNIOR = 1).
     * Les anciens libellés du profil gardent exactement le rang historique
     * (Stagiaire 0, Junior 1, Confirmé 2, Senior 3, Lead/Manager 4 ; « débutant » seul reste 0).
     */
    static int candidateRank(String level) {
        if (level == null || level.isBlank()) return -1;
        String l = TextMatcher.compact(level);
        if (l.equals("none") || l.equals("aucuneexperiencerequise") || l.equals("sansexperience")) return 0;
        if (l.equals("junior") || l.startsWith("debutantmoins") || l.equals("debutantmoinsde2ans")) return 1;
        if (l.equals("intermediate") || l.startsWith("confirme2") || l.equals("confirme2a5ans")) return 2;
        if (l.equals("senior") || l.startsWith("senior5") || l.equals("senior5a10ans")) return 3;
        if (l.equals("expert") || l.startsWith("expertplus") || l.equals("expertplusde10ans") || l.equals("expertlead")) return 4;
        if (l.startsWith("stagi") || l.startsWith("debut") || l.startsWith("etud")) return 0;
        if (l.startsWith("junior")) return 1;
        if (l.startsWith("confirm") || l.startsWith("inter")) return 2;
        if (l.startsWith("senior")) return 3;
        if (l.startsWith("lead") || l.startsWith("manag") || l.startsWith("expert")) return 4;
        return -1;
    }

    private int candidateRank(User candidate) {
        if (candidate == null) return -1;
        int level = candidateRank(candidate.getExperienceLevel());
        if (level >= 0) return level;
        long months = experienceMonths(candidate.getProfileExperiences());
        if (months < 0) return -1;
        if (months < 12) return 0;
        if (months < 36) return 1;
        if (months < 72) return 2;
        if (months < 120) return 3;
        return 4;
    }

    private int educationRank(User candidate) {
        if (candidate == null) return -1;
        int highest = -1;
        JsonNode education = storedJson(candidate.getProfileEducations(), "formations");
        if (education.isArray()) {
            for (JsonNode row : education) {
                highest = Math.max(highest, degreeRank(firstText(row, "degree", "educationLevel", "title")));
            }
        }
        JsonNode sections = storedJson(candidate.getCvSections(), "sections du CV");
        highest = Math.max(highest, degreeRank(firstText(sections, "education_degree")));
        highest = Math.max(highest, degreeRank(firstText(sections, "education")));
        return highest;
    }

    private long experienceMonths(String json) {
        JsonNode rows = storedJson(json, "expériences");
        if (!rows.isArray()) return -1;
        record Period(YearMonth start, YearMonth end) {}
        List<Period> periods = new ArrayList<>();
        for (JsonNode row : rows) {
            YearMonth start = period(text(row.path("startDate")), false);
            YearMonth end = period(text(row.path("endDate")), true);
            if (row.path("current").asBoolean(false)) end = YearMonth.now();
            if (start != null && end != null && !end.isBefore(start)) periods.add(new Period(start, end));
        }
        if (periods.isEmpty()) return -1;
        periods.sort(Comparator.comparing(Period::start));
        long months = 0;
        YearMonth start = periods.get(0).start();
        YearMonth end = periods.get(0).end();
        for (int i = 1; i < periods.size(); i++) {
            Period next = periods.get(i);
            if (!next.start().isAfter(end.plusMonths(1))) {
                if (next.end().isAfter(end)) end = next.end();
            } else {
                months += ChronoUnit.MONTHS.between(start, end) + 1;
                start = next.start();
                end = next.end();
            }
        }
        return months + ChronoUnit.MONTHS.between(start, end) + 1;
    }

    private YearMonth period(String value, boolean end) {
        if (value == null || value.isBlank()) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(\\d{4})(?:-(\\d{1,2}))?.*$").matcher(value.trim());
        if (!matcher.matches()) return null;
        int year = Integer.parseInt(matcher.group(1));
        int month = matcher.group(2) == null ? (end ? 12 : 1) : Integer.parseInt(matcher.group(2));
        if (month < 1 || month > 12) return null;
        return YearMonth.of(year, month);
    }

    private int degreeRank(String degree) {
        String value = TextMatcher.compact(degree);
        if (value.isBlank()) return -1;
        if (value.contains("doctorat") || value.contains("doctorate") || value.contains("phd")) return 5;
        if (value.contains("bac5") || value.contains("bacplus5") || value.contains("master")
                || value.contains("ingenieur") || value.contains("cycleingenieur")) return 4;
        if (value.contains("bac4") || value.contains("bacplus4")) return 3;
        if (value.contains("bac3") || value.contains("bacplus3") || value.contains("licence")
                || value.contains("bachelor")) return 2;
        if (value.contains("bac2") || value.contains("bacplus2") || value.contains("bts")
                || value.contains("dut") || value.contains("deug")) return 1;
        if (value.contains("baccalaureat") || value.equals("bac")) return 0;
        return -1;
    }

    private String candidateSkills(User candidate) {
        if (candidate == null) return "";
        String languages = languageText(candidate);
        return String.join(",", split(candidate.getSkills())) + (languages.isBlank() ? "" : "," + languages);
    }

    private String languageText(User candidate) {
        if (candidate == null) return "";
        JsonNode sections = storedJson(candidate.getCvSections(), "sections du CV");
        return firstText(sections, "languages", "language");
    }

    private boolean hasRows(String json) {
        JsonNode rows = storedJson(json, "profil");
        return rows.isArray() && !rows.isEmpty();
    }

    private JsonNode storedJson(String json, String label) {
        if (json == null || json.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Données de " + label + " invalides", e);
        }
    }

    private String firstText(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.path(name);
            if (!value.isMissingNode() && !value.isNull() && !value.asText().isBlank()) return value.asText();
        }
        return "";
    }

    private String text(JsonNode node) {
        return node == null || node.isNull() ? "" : node.asText("");
    }

    private static final String[] RANK_LABEL = {"Sans expérience", "Junior", "Confirmé", "Senior", "Expert / Lead"};

    private static Criterion experience(int have, ExperienceLevel offerLevel) {
        String label = "Expérience";
        if (offerLevel == null) return new Criterion("EXPERIENCE", label, W_EXPERIENCE, false, null, 0, "Non précisé par l'offre", List.of(), List.of());
        int need = offerLevel.ordinal();
        if (have < 0) return new Criterion("EXPERIENCE", label, W_EXPERIENCE, true, 0.0, 0,
                "Profil incomplet : aucune expérience datée ou niveau renseigné (score de ce critère : 0).", List.of(), List.of());
        int diff = have - need;
        double ratio = diff == 0 ? 1.0 : diff == 1 ? 0.9 : diff >= 2 ? 0.6 : diff == -1 ? 0.5 : 0.1;
        String text = "Profil " + RANK_LABEL[have] + " · offre " + RANK_LABEL[need]
                + (diff == 0 ? " : même niveau" : diff > 0 ? (diff >= 2 ? " : nettement surqualifié" : " : un niveau au-dessus") : (diff == -1 ? " : un niveau en dessous" : " : écart important"));
        return new Criterion("EXPERIENCE", label, W_EXPERIENCE, true, ratio, 0, text, List.of(), List.of());
    }

    private static Criterion education(int have, EducationLevel offerLevel) {
        String label = "Formation";
        if (offerLevel == null) return new Criterion("EDUCATION", label, W_EDUCATION, false, null, 0, "Non précisé par l'offre", List.of(), List.of());
        int need = offerLevel.ordinal();
        if (have < 0) return new Criterion("EDUCATION", label, W_EDUCATION, true, 0.0, 0,
                "Profil incomplet : diplôme non renseigné ou non identifiable (score de ce critère : 0).", List.of(), List.of());
        int diff = have - need;
        double ratio = diff >= 0 ? 1.0 : diff == -1 ? 0.5 : 0.0;
        return new Criterion("EDUCATION", label, W_EDUCATION, true, ratio, 0,
                "Niveau d'études du profil : " + EducationLevel.values()[have].name()
                        + " · minimum demandé : " + offerLevel.name(), List.of(), List.of());
    }

    private static WorkMode modeOf(String token) {
        String k = TextMatcher.compact(token);
        if (k.startsWith("remote") || k.startsWith("teletravail") || k.startsWith("distance")) return WorkMode.REMOTE;
        if (k.startsWith("hybrid")) return WorkMode.HYBRID;
        if (k.startsWith("surplace") || k.startsWith("sursite") || k.startsWith("presentiel")) return WorkMode.ONSITE;
        return null;
    }

    /** Condition affichée (poids 0) : n'entre pas dans le score. */
    private static Criterion location(String prefs, JobOffer offer) {
        String label = "Lieu et mode de travail";
        String loc = offer.getLocation() == null ? "" : offer.getLocation();
        WorkMode mode = offer.getWorkMode();
        String[] parts = loc.split("[·,/|-]");
        String city = parts.length > 0 ? parts[0].trim() : "";
        if (mode == null) for (String p : parts) { WorkMode m = modeOf(p); if (m != null) { mode = m; break; } }
        if (modeOf(city) != null) { if (mode == null) mode = modeOf(city); city = ""; }
        if (city.isBlank() && mode == null) return new Criterion("LOCATION", label, 0, false, null, 0, "Non précisé par l'offre", List.of(), List.of());
        List<String> tokens = split(prefs);
        if (tokens.isEmpty()) return new Criterion("LOCATION", label, 0, true, 0.0, 0, "Aucun lieu ni mode de travail préféré dans le profil (condition non notée).", List.of(), List.of());
        java.util.EnumSet<WorkMode> modes = java.util.EnumSet.noneOf(WorkMode.class);
        List<String> cities = new ArrayList<>();
        for (String t : tokens) { WorkMode m = modeOf(t); if (m != null) modes.add(m); else cities.add(TextMatcher.compact(t)); }
        String offerText = (city.isBlank() ? "" : city) + (mode == null ? "" : (city.isBlank() ? "" : " · ") + MODE_LABEL.get(mode));
        double ratio;
        String why;
        if (mode == WorkMode.REMOTE) {
            ratio = modes.isEmpty() || modes.contains(WorkMode.REMOTE) ? 1.0 : 0.8;
            why = ratio == 1 ? "télétravail accepté" : "télétravail, non demandé dans le profil";
        } else {
            boolean cityOk = !city.isBlank() && cities.contains(TextMatcher.compact(city));
            boolean onlyRemote = !modes.isEmpty() && modes.stream().allMatch(m -> m == WorkMode.REMOTE);
            if (onlyRemote) { ratio = 0.3; why = "le profil ne cherche que du télétravail"; }
            else if (cityOk) {
                ratio = mode == WorkMode.ONSITE && !modes.isEmpty() && !modes.contains(WorkMode.ONSITE) ? 0.8 : 1.0;
                why = ratio == 1 ? "ville dans les préférences du profil" : "ville dans les préférences du profil, mais 100 % sur site";
            } else if (cities.isEmpty() || city.isBlank()) { ratio = 0; why = "lieu non comparable"; }
            else { ratio = 0.2; why = "ville hors des préférences du profil (mobilité à prévoir)"; }
        }
        return new Criterion("LOCATION", label, 0, true, ratio, 0, offerText + " : " + why, List.of(), List.of());
    }

    private static final Map<WorkMode, String> MODE_LABEL = Map.of(WorkMode.ONSITE, "Sur site", WorkMode.HYBRID, "Hybride", WorkMode.REMOTE, "Télétravail");

    private static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return java.util.Arrays.stream(csv.split("[,;]")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
