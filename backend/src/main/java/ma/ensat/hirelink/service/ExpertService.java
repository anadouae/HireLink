package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Experts partenaires : inscription directe (compte expert à vérifier) ou ancienne candidature, validation,
 * profil publié, packs autorisés (limités aux domaines), lien d'accès sans mot de passe (jeton haché, usage unique,
 * 7 jours).
 */
@Service
public class ExpertService {

    /** Types d'accompagnement (« packs proposés ») : un par pack proposé aux candidats (même code). Champ historique « domains ». */
    public static final Map<String, String> DOMAINS = linked(
            "CV", "CV optimisé ATS",
            "ENTRETIEN", "Préparation aux entretiens",
            "COMPLET", "Accompagnement premier emploi");
    public static final Map<String, String> DELIVERY = linked(
            "VISIO", "Visio",
            "TELEPHONE", "Téléphone",
            "EMAIL", "E-mail",
            "PRESENTIEL", "Présentiel");
    /**
     * Domaines d'expertise (secteurs) : un principal et des secondaires facultatifs, distincts des types de pack
     * ci-dessus. Mêmes valeurs que le filtre « Secteur » des offres (paramètre sector de /catalog/offers), pour que
     * le filtre et la correspondance renvoient au secteur visé par le candidat.
     */
    public static final Map<String, String> SECTORS = linked(
            "Informatique", "Informatique",
            "Finance", "Finance",
            "Santé", "Santé",
            "Commerce", "Commerce",
            "Industrie", "Industrie",
            "Services", "Services",
            "Éducation", "Éducation");
    public static final Map<String, String> LANGUAGES = linked(
            "fr", "Français",
            "ar", "Arabe",
            "en", "Anglais",
            "es", "Espagnol",
            "de", "Allemand",
            "it", "Italien",
            "zgh", "Amazighe");
    public static final List<String> LANGUAGE_LEVELS = List.of("A1", "A2", "B1", "B2", "C1", "C2", "NATIF");
    static final int MAX_SKILLS = 20, MAX_CERTIFICATIONS = 10;
    static final Duration INVITE_TTL = Duration.ofDays(7);
    private static final int PHOTO_MAX = 2_000_000;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^[+0-9 ().-]{6,30}$");

    private final ExpertApplicationRepository applications;
    private final TrainerRepository trainers;
    private final TrainerPackRepository trainerPacks;
    private final PrepPackRepository packs;
    private final ExpertAccessTokenRepository tokens;
    private final UserRepository users;
    private final CvStorage storage;
    private final AuditService audit;
    private final NotificationService notifications;
    private final ExpertRatingService ratings;
    private final ExpertSkillRepository skills;
    private final ExpertCalendarService calendar;
    private final ExpertMatchingService matching;
    private final SecureRandom random = new SecureRandom();

    @Value("${hirelink.frontend.base-url:http://localhost:5500}")
    private String frontendBase;

    public ExpertService(ExpertApplicationRepository applications, TrainerRepository trainers,
                         TrainerPackRepository trainerPacks, PrepPackRepository packs,
                         ExpertAccessTokenRepository tokens, UserRepository users, CvStorage storage,
                         AuditService audit, NotificationService notifications,
                         ExpertRatingService ratings, ExpertSkillRepository skills,
                         ExpertCalendarService calendar, ExpertMatchingService matching) {
        this.applications = applications;
        this.trainers = trainers;
        this.trainerPacks = trainerPacks;
        this.packs = packs;
        this.tokens = tokens;
        this.users = users;
        this.storage = storage;
        this.audit = audit;
        this.notifications = notifications;
        this.ratings = ratings;
        this.skills = skills;
        this.calendar = calendar;
        this.matching = matching;
    }

    /* ---------------- inscription directe d'un expert ---------------- */

    /**
     * Fiche expert d'un compte inscrit avec le rôle expert (FORMATEUR) : profil non publié, en attente de
     * vérification par l'équipe. Les packs choisis sont limités aux domaines déclarés.
     */
    @Transactional
    public Trainer registerSelf(User u, List<String> domains, List<String> methods, String bio, String profileUrl) {
        if (u == null || u.getRole() != Role.FORMATEUR) throw bad("Compte expert attendu.");
        String text = bio == null ? "" : bio.trim();
        if (text.length() < 40) throw bad("Présentez votre parcours en quelques phrases (40 caractères minimum).");
        if (text.length() > 1500) throw bad("Votre présentation dépasse 1 500 caractères.");
        String domainCodes = codes(domains, DOMAINS, "Choisissez au moins un pack que vous souhaitez proposer.");
        String delivery = codes(methods, DELIVERY, "Choisissez au moins une façon d'accompagner les candidats.");
        String url = url(profileUrl);
        Trainer t = trainers.findByUser_Id(u.getId()).orElseGet(Trainer::new);
        boolean created = t.getId() == null;
        t.setUser(u);
        t.setFullName(clip(u.getFullName(), 120));
        t.setEmail(u.getEmail());
        t.setPhone(clip(u.getPhone(), 40));
        t.setBio(text);
        t.setProfileUrl(url);
        t.setDomains(domainCodes);
        t.setDeliveryMethods(delivery);
        t.setStatus("ACTIVE");
        t.setActive(true);
        if (created || !t.isVerified()) {
            t.setPublished(false);
            t.setVerificationStatus("PENDING");
        }
        trainers.save(t);
        replacePacks(t, packs.findByActiveTrueOrderBySortOrderAsc().stream()
                .filter(p -> split(domainCodes).contains(p.getCode())).map(PrepPack::getId).toList());
        audit.ok("EXPERT_SIGNUP", u, "TRAINER", t.getId(), domainCodes);
        if (created) {
            users.findByRole(Role.ADMINISTRATEUR).forEach(a ->
                    notifications.push("prep", a.getId(), "Nouvel expert à vérifier",
                            t.getFullName() + " a créé un compte expert. Vérifiez son profil dans Préparation et experts.", "INFO"));
        }
        return t;
    }

    /** Vérification par l'équipe d'un expert inscrit : validation (profil publié) ou refus (profil masqué). */
    @Transactional
    public Map<String, Object> verify(User admin, Long trainerId, boolean approve, String note) {
        Trainer t = trainers.findById(trainerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        t.setVerificationStatus(approve ? "APPROVED" : "REJECTED");
        t.setVerificationNote(clip(note, 1000));
        t.setVerifiedAt(Instant.now());
        t.setVerifiedByUserId(admin == null ? null : admin.getId());
        t.setPublished(approve);
        if (approve) {
            t.setActive(true);
            t.setStatus("ACTIVE");
        }
        trainers.save(t);
        if (approve && packIdsOf(t.getId()).isEmpty()) {
            replacePacks(t, packs.findByActiveTrueOrderBySortOrderAsc().stream()
                    .filter(p -> split(t.getDomains()).contains(p.getCode())).map(PrepPack::getId).toList());
        }
        audit.ok(approve ? "EXPERT_VERIFIED" : "EXPERT_VERIFICATION_REFUSED", admin, "TRAINER", t.getId(), t.getFullName());
        if (t.getUser() != null) {
            notifications.push("prep", t.getUser().getId(),
                    approve ? "Profil expert vérifié" : "Profil expert non retenu",
                    approve ? "Votre profil est vérifié et visible des candidats sur vos packs. Ajoutez vos créneaux dans Planning."
                            : "Votre profil expert n'a pas été retenu pour le moment." + (t.getVerificationNote() == null ? "" : " Motif : " + t.getVerificationNote())
                            + " Pour toute question : support@hirelink.ma.",
                    approve ? "INFO" : "WARN");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("trainerId", t.getId());
        out.put("verificationStatus", t.getVerificationStatus());
        out.put("published", t.isPublished());
        out.put("packIds", packIdsOf(t.getId()));
        return out;
    }

    /** Message de l'équipe à un expert, ou à tous les experts actifs si {@code trainerId} est vide. */
    @Transactional
    public Map<String, Object> notifyExperts(User admin, Long trainerId, String title, String body) {
        String head = clean(title, 120);
        String text = body == null ? "" : body.trim();
        if (head.length() < 2) throw bad("Indiquez un titre.");
        if (text.isEmpty() || text.length() > 1000) throw bad("Le message doit faire entre 1 et 1 000 caractères.");
        List<Trainer> targets = trainerId == null
                ? trainers.findByActiveTrueOrderByFullNameAsc()
                : List.of(trainers.findById(trainerId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable")));
        int sent = 0;
        for (Trainer t : targets) {
            if (t.getUser() == null) continue;
            notifications.push("prep", t.getUser().getId(), head, text, "INFO");
            sent++;
        }
        audit.ok("EXPERT_NOTIFIED", admin, "TRAINER", trainerId == null ? "ALL" : trainerId, sent + " destinataire(s)");
        return Map.of("sent", sent);
    }

    /* ---------------- validation ---------------- */

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listApplications(String status) {
        String st = clean(status, 16).toUpperCase(Locale.ROOT);
        List<ExpertApplication> list = st.isEmpty() ? applications.findAllByOrderByCreatedAtDesc()
                : applications.findByStatusOrderByCreatedAtDesc(st);
        return list.stream().map(this::applicationMap).toList();
    }

    @Transactional
    public Map<String, Object> approve(User admin, Long id, String note) {
        ExpertApplication a = pendingApplication(id);
        User u = users.findByEmailIgnoreCase(a.getEmail()).orElse(null);
        if (u != null && u.getRole() != Role.FORMATEUR) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette adresse appartient déjà à un compte candidat, recruteur ou administrateur.");
        }
        if (u == null) u = users.save(newExpertUser(a.getEmail(), a.getFullName()));
        final User account = u;
        Trainer t = trainers.findByUser_Id(account.getId()).orElseGet(Trainer::new);
        t.setUser(account);
        t.setFullName(a.getFullName());
        t.setEmail(a.getEmail());
        t.setPhone(a.getPhone());
        t.setBio(a.getBio());
        t.setProfileUrl(a.getProfileUrl());
        t.setDomains(a.getDomains());
        t.setDeliveryMethods(a.getDeliveryMethods());
        t.setStatus("ACTIVE");
        t.setActive(true);
        t.setPublished(true);
        trainers.save(t);
        // Packs par défaut : ceux qui correspondent aux domaines déclarés (ajustables ensuite).
        List<Long> packIds = packs.findByActiveTrueOrderBySortOrderAsc().stream()
                .filter(p -> split(t.getDomains()).contains(p.getCode()))
                .map(PrepPack::getId).toList();
        replacePacks(t, packIds);

        a.setStatus("APPROVED");
        a.setAdminNote(clip(note, 1000));
        a.setReviewedByUserId(admin.getId());
        a.setReviewedAt(Instant.now());
        a.setTrainerId(t.getId());
        applications.save(a);
        audit.ok("EXPERT_APPROVED", admin, "EXPERT_APPLICATION", a.getId(), t.getFullName());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("application", applicationMap(a));
        out.put("trainerId", t.getId());
        out.put("invite", issue(admin, t));
        return out;
    }

    @Transactional
    public Map<String, Object> reject(User admin, Long id, String note) {
        ExpertApplication a = pendingApplication(id);
        a.setStatus("REJECTED");
        a.setAdminNote(clip(note, 1000));
        a.setReviewedByUserId(admin.getId());
        a.setReviewedAt(Instant.now());
        applications.save(a);
        audit.ok("EXPERT_REJECTED", admin, "EXPERT_APPLICATION", a.getId(), a.getEmail());
        return applicationMap(a);
    }

    public record FileOut(Resource resource, String mediaType, String fileName) {}

    @Transactional(readOnly = true)
    public FileOut proof(Long id) {
        ExpertApplication a = applications.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable"));
        Resource r = storage.load(a.getProofStorage());
        if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable");
        return new FileOut(r, storage.mediaType(a.getProofStorage()), a.getProofName());
    }

    /* ---------------- lien d'accès ---------------- */

    @Transactional
    public Map<String, Object> issueInvite(User admin, Long trainerId) {
        Trainer t = trainers.findById(trainerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        if (!t.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Expert désactivé");
        if (t.getUser() == null) {
            String email = clean(t.getEmail(), 180).toLowerCase(Locale.ROOT);
            if (!EMAIL.matcher(email).matches()) throw bad("Renseignez l'e-mail de l'expert avant de créer son lien.");
            User u = users.findByEmailIgnoreCase(email).orElse(null);
            if (u != null && u.getRole() != Role.FORMATEUR) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette adresse appartient déjà à un autre type de compte");
            }
            t.setUser(u != null ? u : users.save(newExpertUser(email, t.getFullName())));
            trainers.save(t);
        }
        return issue(admin, t);
    }

    private Map<String, Object> issue(User admin, Trainer t) {
        Instant now = Instant.now();
        tokens.revokeOpen(t.getId(), now);
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        ExpertAccessToken e = new ExpertAccessToken();
        e.setTrainerId(t.getId());
        e.setUserId(t.getUser().getId());
        e.setTokenHash(SessionService.sha256(token));
        e.setExpiresAt(now.plus(INVITE_TTL));
        e.setCreatedByUserId(admin == null ? null : admin.getId());
        tokens.save(e);
        audit.ok("EXPERT_INVITE_ISSUED", admin, "TRAINER", t.getId(), "expire " + e.getExpiresAt());
        Map<String, Object> out = new LinkedHashMap<>();
        // Jeton dans le fragment (#) : il n'apparaît ni dans les journaux du serveur web ni dans le Referer.
        out.put("link", frontendBase.replaceAll("/$", "") + "/expert-acces.html#t=" + token);
        out.put("expiresAt", e.getExpiresAt());
        out.put("email", t.getEmail());
        out.put("phone", t.getPhone());
        return out;
    }

    /** Consomme le jeton (usage unique) et renvoie le compte expert à connecter. */
    @Transactional
    public User consumeInvite(String rawToken) {
        String token = clean(rawToken, 200);
        ResponseStatusException invalid = new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Lien invalide ou expiré. Demandez un nouveau lien d'accès.");
        if (token.length() < 20) throw invalid;
        ExpertAccessToken e = tokens.findForUpdate(SessionService.sha256(token)).orElseThrow(() -> invalid);
        Instant now = Instant.now();
        if (e.getUsedAt() != null || e.getRevokedAt() != null || !e.getExpiresAt().isAfter(now)) throw invalid;
        e.setUsedAt(now);
        tokens.save(e);
        Trainer t = trainers.findById(e.getTrainerId()).orElseThrow(() -> invalid);
        User u = users.findById(e.getUserId()).orElseThrow(() -> invalid);
        if (!t.isActive() || u.getRole() != Role.FORMATEUR || t.getUser() == null
                || !t.getUser().getId().equals(u.getId())) throw invalid;
        return u;
    }

    /* ---------------- packs autorisés ---------------- */

    @Transactional
    public Map<String, Object> setPacks(User admin, Long trainerId, List<Long> packIds) {
        Trainer t = trainers.findById(trainerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        replacePacks(t, packIds == null ? List.of() : packIds);
        audit.ok("EXPERT_PACKS", admin, "TRAINER", t.getId(), String.valueOf(packIds));
        return Map.of("trainerId", t.getId(), "packIds", packIdsOf(t.getId()));
    }

    /** Remplace les packs d'un expert ; refuse tout pack hors de ses domaines. */
    void replacePacks(Trainer t, List<Long> packIds) {
        Set<String> domains = split(t.getDomains());
        Set<Long> unique = new LinkedHashSet<>(packIds);
        for (Long id : unique) {
            PrepPack p = packs.findById(id).orElseThrow(() -> bad("Pack introuvable"));
            if (!domains.contains(p.getCode())) {
                throw bad("« " + p.getLabel() + " » ne fait pas partie des types d'accompagnement déclarés par cet expert.");
            }
        }
        trainerPacks.deleteByTrainer(t.getId());
        trainerPacks.flush();
        for (Long id : unique) trainerPacks.save(new TrainerPack(t.getId(), id));
    }

    public List<Long> packIdsOf(Long trainerId) {
        return trainerPacks.findByTrainerId(trainerId).stream().map(TrainerPack::getPackId).sorted().toList();
    }

    /* ---------------- profils publiés (candidats) ---------------- */

    /** Experts publiés, filtrables par secteur (principal ou secondaire) et par code de pack. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> publishedExperts(String domaine, String pack) {
        String sector = domaine == null || domaine.isBlank() ? null : sectorKey(domaine);
        if (domaine != null && !domaine.isBlank() && sector == null) throw bad("Domaine inconnu : " + clip(domaine, 40));
        String packCode = pack == null || pack.isBlank() ? null : pack.trim().toUpperCase(Locale.ROOT);
        List<Trainer> list = trainers.findByActiveTrueOrderByFullNameAsc().stream()
                .filter(t -> t.isPublished() && t.isVerified())
                .filter(t -> sector == null || sector.equals(t.getMainSector()) || split(t.getSecondarySectors()).contains(sector))
                .toList();
        Map<Long, List<ExpertSkill>> skillsBy = skills.findByTrainerIdIn(list.stream().map(Trainer::getId).toList()).stream()
                .sorted(Comparator.comparingInt(ExpertSkill::getSortOrder))
                .collect(Collectors.groupingBy(ExpertSkill::getTrainerId));
        Map<Long, ExpertRatingService.Summary> notes = ratings.summaries(list.stream().map(Trainer::getId).toList());
        Map<Long, List<Long>> byTrainer = trainerPacks.findByTrainerIdIn(list.stream().map(Trainer::getId).toList())
                .stream().collect(Collectors.groupingBy(TrainerPack::getTrainerId,
                        Collectors.mapping(TrainerPack::getPackId, Collectors.toList())));
        Map<Long, PrepPack> activePacks = packs.findByActiveTrueOrderBySortOrderAsc().stream()
                .collect(Collectors.toMap(PrepPack::getId, p -> p));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Trainer t : list) {
            List<Long> ids = byTrainer.getOrDefault(t.getId(), List.of()).stream()
                    .filter(activePacks::containsKey).sorted().toList();
            if (ids.isEmpty()) continue;
            if (packCode != null && ids.stream().noneMatch(i -> packCode.equals(activePacks.get(i).getCode()))) continue;
            Map<String, Object> m = publicProfile(t, skillsBy.getOrDefault(t.getId(), List.of()));
            m.put("packIds", ids);
            m.put("packLabels", ids.stream().map(i -> activePacks.get(i).getLabel()).toList());
            m.put("packCodes", ids.stream().map(i -> activePacks.get(i).getCode()).toList());
            m.put("packs", ids.stream().map(i -> packMap(activePacks.get(i))).toList());
            ExpertRatingService.Summary s = notes.get(t.getId());
            m.put("ratingAverage", s == null ? null : s.average());
            m.put("ratingCount", s == null ? 0 : s.count());
            List<ExpertCalendarService.FreeSlot> free = calendar.bookable(t.getId(), ExpertMatchingService.AVAILABILITY_DAYS);
            m.put("freeSlots14", free.size());
            m.put("nextSlots", free.stream().limit(3).map(this::freeMap).toList());
            out.add(m);
        }
        return out;
    }

    /**
     * Liste vue par un utilisateur : pour un candidat, chaque expert reçoit un score de correspondance (0-100) et
     * ses raisons ; la liste est triée par score et les trois premiers sont marqués « topPick ».
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> expertsFor(User viewer, String domaine, String pack) {
        List<Map<String, Object>> list = publishedExperts(domaine, pack);
        if (viewer == null || viewer.getRole() != Role.CANDIDAT || list.isEmpty()) return list;
        ExpertMatchingService.CandidateSignals c = matching.forCandidate(viewer, pack);
        for (Map<String, Object> m : list) {
            ExpertMatchingService.Result r = ExpertMatchingService.score(c, signals(m));
            m.put("matchScore", r.score());
            m.put("matchReasons", r.reasons());
        }
        List<Map<String, Object>> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.get("matchScore")).reversed()
                .thenComparing(m -> String.valueOf(m.get("fullName"))));
        for (int i = 0; i < sorted.size(); i++) sorted.get(i).put("topPick", i < 3);
        return sorted;
    }

    /** Fiche détaillée d'un expert publié : profil, packs, avis (répartition et derniers commentaires), créneaux libres. */
    @Transactional(readOnly = true)
    public Map<String, Object> publishedExpert(Long id, User viewer) {
        Trainer t = trainers.findById(id).filter(x -> x.isActive() && x.isPublished() && x.isVerified())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        List<PrepPack> offered = packIdsOf(t.getId()).stream().map(packs::findById).flatMap(Optional::stream)
                .filter(PrepPack::isActive).sorted(Comparator.comparingInt(PrepPack::getSortOrder)).toList();
        if (offered.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable");
        Map<String, Object> m = publicProfile(t, skills.findByTrainerIdOrderBySortOrderAsc(t.getId()));
        m.put("packIds", offered.stream().map(PrepPack::getId).toList());
        m.put("packLabels", offered.stream().map(PrepPack::getLabel).toList());
        m.put("packCodes", offered.stream().map(PrepPack::getCode).toList());
        m.put("packs", offered.stream().map(this::packMap).toList());
        Map<String, Object> reviews = ratings.publicReviews(t.getId(), 5);
        m.put("ratingAverage", reviews.get("average"));
        m.put("ratingCount", reviews.get("count"));
        m.put("reviews", reviews);
        List<ExpertCalendarService.FreeSlot> free = calendar.bookable(t.getId(), ExpertCalendarService.HORIZON_DAYS);
        m.put("freeSlots14", free.stream().filter(f -> f.start().isBefore(Instant.now().plus(Duration.ofDays(ExpertMatchingService.AVAILABILITY_DAYS)))).count());
        m.put("nextSlots", free.stream().limit(12).map(this::freeMap).toList());
        if (viewer != null && viewer.getRole() == Role.CANDIDAT) {
            ExpertMatchingService.Result r = ExpertMatchingService.score(matching.forCandidate(viewer, null), signals(m));
            m.put("matchScore", r.score());
            m.put("matchReasons", r.reasons());
        }
        return m;
    }

    public Map<String, Object> publicProfile(Trainer t) {
        return publicProfile(t, skills.findByTrainerIdOrderBySortOrderAsc(t.getId()));
    }

    public Map<String, Object> publicProfile(Trainer t, List<ExpertSkill> skillRows) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("fullName", t.getFullName());
        m.put("initials", initials(t.getFullName()));
        m.put("headline", t.getHeadline());
        m.put("bio", t.getBio());
        m.put("domains", labels(t.getDomains(), DOMAINS));
        m.put("deliveryMethods", labels(t.getDeliveryMethods(), DELIVERY));
        m.put("hasPhoto", t.getPhotoStorage() != null);
        m.put("photoUrl", t.getPhotoStorage() == null ? null : "/api/v1/prep/experts/" + t.getId() + "/photo");
        m.put("mainSector", t.getMainSector());
        m.put("mainSectorLabel", t.getMainSector() == null ? null : SECTORS.getOrDefault(t.getMainSector(), t.getMainSector()));
        m.put("secondarySectors", List.copyOf(split(t.getSecondarySectors())));
        m.put("secondarySectorLabels", labels(t.getSecondarySectors(), SECTORS));
        m.put("yearsExperience", t.getYearsExperience());
        m.put("languages", languagesOf(t.getLanguages()));
        m.put("certifications", lines(t.getCertifications()));
        m.put("skills", skillRows.stream().map(s -> {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("name", s.getName());
            sm.put("category", s.getCategory());
            sm.put("level", s.getLevel());
            return sm;
        }).toList());
        return m;
    }

    private Map<String, Object> packMap(PrepPack p) {
        Map<String, Object> pm = new LinkedHashMap<>();
        pm.put("id", p.getId());
        pm.put("code", p.getCode());
        pm.put("label", p.getLabel());
        pm.put("priceTtcMad", p.getPriceTtcMad());
        return pm;
    }

    private Map<String, Object> freeMap(ExpertCalendarService.FreeSlot f) {
        return ExpertCalendarService.slotItem(f.slotId(), f.start(), f.end(), "FREE", f.source());
    }

    /** Signaux de correspondance d'un expert déjà mis en forme par publishedExperts. */
    @SuppressWarnings("unchecked")
    public static ExpertMatchingService.ExpertSignals signals(Map<String, Object> m) {
        Set<String> skillNames = new HashSet<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) m.getOrDefault("skills", List.of())) {
            skillNames.add(String.valueOf(s.get("name")));
        }
        Object avg = m.get("ratingAverage");
        Object cnt = m.get("ratingCount");
        Object free = m.get("freeSlots14");
        return new ExpertMatchingService.ExpertSignals((String) m.get("mainSector"),
                new HashSet<>((List<String>) m.getOrDefault("secondarySectors", List.of())), skillNames,
                new HashSet<>((List<String>) m.getOrDefault("packCodes", List.of())),
                avg instanceof Number n ? n.doubleValue() : null,
                cnt instanceof Number n ? n.intValue() : 0,
                free instanceof Number n ? n.intValue() : 0);
    }

    @Transactional(readOnly = true)
    public FileOut photo(Long trainerId, User viewer) {
        Trainer t = trainers.findById(trainerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo introuvable"));
        boolean own = t.getUser() != null && viewer != null && t.getUser().getId().equals(viewer.getId());
        boolean admin = viewer != null && viewer.getRole() == Role.ADMINISTRATEUR;
        if (t.getPhotoStorage() == null || !(own || admin || (t.isPublished() && t.isActive()))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo introuvable");
        }
        Resource r = storage.load(t.getPhotoStorage());
        if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo introuvable");
        return new FileOut(r, storage.mediaType(t.getPhotoStorage()), "photo");
    }

    /* ---------------- espace expert : profil ---------------- */

    public Trainer requireTrainer(User u) {
        if (u == null || u.getRole() != Role.FORMATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux experts partenaires");
        }
        return trainers.findByUser_Id(u.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Aucun profil expert n'est lié à ce compte"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> me(User u) {
        return ownProfile(requireTrainer(u));
    }

    @Transactional
    public Map<String, Object> updateMe(User u, Map<String, Object> body) {
        Trainer t = requireTrainer(u);
        if (body.containsKey("bio")) {
            String bio = str(body.get("bio"));
            if (bio.length() < 40 || bio.length() > 1500) throw bad("La présentation doit faire entre 40 et 1 500 caractères.");
            t.setBio(bio);
        }
        if (body.containsKey("domains")) {
            t.setDomains(codes(list(body.get("domains")), DOMAINS, "Choisissez au moins un type d'accompagnement (CV, entretien ou complet)."));
            Set<String> domains = split(t.getDomains());
            List<Long> keep = packIdsOf(t.getId()).stream()
                    .filter(id -> packs.findById(id).map(p -> domains.contains(p.getCode())).orElse(false)).toList();
            replacePacks(t, keep);
        }
        if (body.containsKey("deliveryMethods")) {
            t.setDeliveryMethods(codes(list(body.get("deliveryMethods")), DELIVERY,
                    "Choisissez au moins une façon d'accompagner les candidats."));
        }
        if (body.containsKey("phone")) {
            String phone = clean(str(body.get("phone")), 40);
            if (!phone.isEmpty() && !PHONE.matcher(phone).matches()) throw bad("Le numéro de téléphone n'est pas valide.");
            t.setPhone(phone.isEmpty() ? null : phone);
        }
        if (body.containsKey("profileUrl")) t.setProfileUrl(url(str(body.get("profileUrl"))));
        if (body.containsKey("headline")) t.setHeadline(clip(clean(str(body.get("headline")), 160), 160));
        if (body.containsKey("mainSector")) {
            String main = str(body.get("mainSector"));
            String key = main.isEmpty() ? null : sectorKey(main);
            if (!main.isEmpty() && key == null) throw bad("Domaine d'expertise principal non reconnu.");
            t.setMainSector(key);
        }
        if (body.containsKey("secondarySectors")) {
            Set<String> keys = new LinkedHashSet<>();
            for (String raw : list(body.get("secondarySectors"))) {
                for (String part : raw.split(",")) {
                    if (part.isBlank()) continue;
                    String key = sectorKey(part);
                    if (key == null) throw bad("Domaine d'expertise non reconnu : " + clip(part.trim(), 40));
                    keys.add(key);
                }
            }
            List<String> ordered = SECTORS.keySet().stream().filter(keys::contains).toList();
            if (ordered.size() > 3) throw bad("Choisissez au plus 3 domaines secondaires.");
            t.setSecondarySectors(ordered.isEmpty() ? null : String.join(",", ordered));
        }
        if (t.getMainSector() != null && t.getSecondarySectors() != null) {
            Set<String> sec = split(t.getSecondarySectors());
            sec.remove(t.getMainSector());
            t.setSecondarySectors(sec.isEmpty() ? null : String.join(",", sec));
        }
        if (body.containsKey("yearsExperience")) {
            String y = str(body.get("yearsExperience"));
            if (y.isEmpty() || "null".equals(y)) {
                t.setYearsExperience(null);
            } else {
                int years;
                try { years = (int) Double.parseDouble(y); } catch (NumberFormatException e) { throw bad("Années d'expérience invalides."); }
                if (years < 0 || years > 60) throw bad("Années d'expérience : entre 0 et 60.");
                t.setYearsExperience(years);
            }
        }
        if (body.containsKey("languages")) t.setLanguages(languagesCsv(body.get("languages")));
        if (body.containsKey("certifications")) {
            List<String> certs = new ArrayList<>();
            for (String c : body.get("certifications") instanceof Collection<?> ? list(body.get("certifications"))
                    : List.of(str(body.get("certifications")).split("\\r?\\n"))) {
                String v = clean(c, 190);
                if (!v.isEmpty()) certs.add(v);
            }
            if (certs.size() > MAX_CERTIFICATIONS) throw bad(MAX_CERTIFICATIONS + " certifications maximum.");
            t.setCertifications(certs.isEmpty() ? null : String.join("\n", certs));
        }
        if (body.containsKey("skills")) replaceSkills(t, body.get("skills"));
        if (body.containsKey("packIds")) {
            // Packs proposés par l'expert : actifs et dans ses domaines (contrôle de replacePacks).
            List<Long> chosen = list(body.get("packIds")).stream().map(v -> {
                try { return Long.parseLong(v.trim()); } catch (NumberFormatException e) { throw bad("Pack invalide"); }
            }).toList();
            for (Long id : chosen) {
                if (!packs.findById(id).map(PrepPack::isActive).orElse(false)) throw bad("Ce pack n'est plus proposé.");
            }
            replacePacks(t, chosen);
        }
        trainers.save(t);
        audit.ok("EXPERT_PROFILE_UPDATED", u, "TRAINER", t.getId(), null);
        return ownProfile(t);
    }

    @Transactional
    public Map<String, Object> updatePhoto(User u, MultipartFile file) {
        Trainer t = requireTrainer(u);
        if (file == null || file.isEmpty()) throw bad("Choisissez une image JPG ou PNG.");
        String previous = t.getPhotoStorage();
        try {
            t.setPhotoStorage(storage.saveDocument("expertphotos", file.getBytes(),
                    Set.of(FileSignature.PNG, FileSignature.JPEG), PHOTO_MAX, "Photo"));
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage() + ". Formats acceptés : JPG, PNG (2 Mo maximum).");
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Enregistrement de la photo impossible.");
        }
        trainers.save(t);
        if (previous != null) storage.delete(previous);
        return ownProfile(t);
    }

    @Transactional
    public Map<String, Object> deletePhoto(User u) {
        Trainer t = requireTrainer(u);
        if (t.getPhotoStorage() != null) {
            storage.delete(t.getPhotoStorage());
            t.setPhotoStorage(null);
            trainers.save(t);
        }
        return ownProfile(t);
    }

    private void replaceSkills(Trainer t, Object raw) {
        List<ExpertSkill> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (raw instanceof Collection<?> items) {
            for (Object o : items) {
                if (!(o instanceof Map<?, ?> s)) throw bad("Compétence invalide.");
                String name = clean(str(s.get("name")), 80);
                if (name.isEmpty()) continue;
                if (!seen.add(name.toLowerCase(Locale.ROOT))) continue;
                String category = clean(str(s.get("category")), 40);
                int level;
                try { level = (int) Double.parseDouble(str(s.get("level"))); } catch (NumberFormatException e) { level = 0; }
                if (level < 1 || level > 5) throw bad("Niveau de « " + name + " » : de 1 à 5.");
                ExpertSkill e = new ExpertSkill();
                e.setTrainerId(t.getId());
                e.setName(name);
                e.setCategory(category.isEmpty() ? "Général" : category);
                e.setLevel(level);
                e.setSortOrder(rows.size());
                rows.add(e);
            }
        } else if (raw != null) {
            throw bad("Compétences invalides.");
        }
        if (rows.size() > MAX_SKILLS) throw bad(MAX_SKILLS + " compétences maximum.");
        skills.deleteByTrainerId(t.getId());
        skills.flush();
        skills.saveAll(rows);
    }

    /** Valeur de référence d'un secteur, sans tenir compte de la casse ni des accents ; null si inconnu. */
    public static String sectorKey(String raw) {
        String n = ExpertMatchingService.norm(raw);
        if (n.isEmpty()) return null;
        for (String k : SECTORS.keySet()) {
            if (ExpertMatchingService.norm(k).equals(n)) return k;
        }
        return null;
    }

    /** Langues saisies en liste [{code, level}] ou en texte « fr:C2,en:B2 » ; renvoie le format stocké. */
    static String languagesCsv(Object raw) {
        List<String> parts = new ArrayList<>();
        if (raw instanceof Collection<?> items) {
            for (Object o : items) {
                if (o instanceof Map<?, ?> m) parts.add(str(m.get("code")) + ":" + str(m.get("level")));
                else parts.add(str(o));
            }
        } else {
            parts.addAll(Arrays.asList(str(raw).split("[,;]")));
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String p : parts) {
            if (p.isBlank() || ":".equals(p.trim())) continue;
            String[] kv = p.split(":", 2);
            String code = kv[0].trim().toLowerCase(Locale.ROOT);
            String level = kv.length > 1 ? kv[1].trim().toUpperCase(Locale.ROOT) : "";
            if (!LANGUAGES.containsKey(code)) throw bad("Langue non reconnue : " + clip(kv[0], 20));
            if (!LANGUAGE_LEVELS.contains(level)) throw bad("Niveau de langue : A1 à C2 ou NATIF.");
            out.put(code, level);
        }
        if (out.isEmpty()) return null;
        return out.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).collect(Collectors.joining(","));
    }

    static List<Map<String, Object>> languagesOf(String csv) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String p : split(csv)) {
            String[] kv = p.split(":", 2);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", kv[0]);
            m.put("label", LANGUAGES.getOrDefault(kv[0], kv[0]));
            m.put("level", kv.length > 1 ? kv[1] : null);
            out.add(m);
        }
        return out;
    }

    static List<String> lines(String text) {
        if (text == null || text.isBlank()) return List.of();
        return Arrays.stream(text.split("\\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private Map<String, Object> ownProfile(Trainer t) {
        Map<String, Object> m = publicProfile(t);
        m.put("email", t.getEmail());
        m.put("phone", t.getPhone());
        m.put("profileUrl", t.getProfileUrl());
        m.put("domainCodes", List.copyOf(split(t.getDomains())));
        m.put("deliveryCodes", List.copyOf(split(t.getDeliveryMethods())));
        m.put("published", t.isPublished());
        List<Map<String, Object>> myPacks = new ArrayList<>();
        for (Long id : packIdsOf(t.getId())) {
            packs.findById(id).ifPresent(p -> {
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("id", p.getId());
                pm.put("code", p.getCode());
                pm.put("label", p.getLabel());
                pm.put("priceTtcMad", p.getPriceTtcMad());
                pm.put("expertSharePct", p.getExpertSharePct());
                pm.put("expertShareMad", PrepEarningService.expertShare(java.math.BigDecimal.valueOf(p.getPriceTtcMad()), p.getExpertSharePct()));
                myPacks.add(pm);
            });
        }
        m.put("packs", myPacks);
        List<Map<String, Object>> catalog = new ArrayList<>();
        for (PrepPack p : packs.findByActiveTrueOrderBySortOrderAsc()) {
            if (!DOMAINS.containsKey(p.getCode())) continue;
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.getId());
            pm.put("code", p.getCode());
            pm.put("label", p.getLabel());
            pm.put("priceTtcMad", p.getPriceTtcMad());
            pm.put("expertSharePct", p.getExpertSharePct());
            pm.put("expertShareMad", PrepEarningService.expertShare(java.math.BigDecimal.valueOf(p.getPriceTtcMad()), p.getExpertSharePct()));
            catalog.add(pm);
        }
        m.put("packCatalog", catalog);
        m.put("verificationStatus", t.getVerificationStatus());
        m.put("verificationNote", "REJECTED".equals(t.getVerificationStatus()) ? t.getVerificationNote() : null);
        m.put("domainCatalog", DOMAINS);
        m.put("deliveryCatalog", DELIVERY);
        m.put("sectorCatalog", SECTORS);
        m.put("languageCatalog", LANGUAGES);
        m.put("languageLevels", LANGUAGE_LEVELS);
        m.put("expertSharePct", PrepEarningService.EXPERT_SHARE_PCT);
        return m;
    }

    /* ---------------- outils ---------------- */

    private Map<String, Object> applicationMap(ExpertApplication a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("fullName", a.getFullName());
        m.put("email", a.getEmail());
        m.put("phone", a.getPhone());
        m.put("domains", labels(a.getDomains(), DOMAINS));
        m.put("domainCodes", List.copyOf(split(a.getDomains())));
        m.put("deliveryMethods", labels(a.getDeliveryMethods(), DELIVERY));
        m.put("bio", a.getBio());
        m.put("profileUrl", a.getProfileUrl());
        m.put("proofName", a.getProofName());
        m.put("proofSize", a.getProofSize());
        m.put("status", a.getStatus());
        m.put("adminNote", a.getAdminNote());
        m.put("trainerId", a.getTrainerId());
        m.put("reviewedAt", a.getReviewedAt());
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private ExpertApplication pendingApplication(Long id) {
        ExpertApplication a = applications.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Candidature introuvable"));
        if (!"PENDING".equals(a.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette candidature a déjà été traitée.");
        }
        return a;
    }

    static User newExpertUser(String email, String name) {
        User u = new User();
        u.setEmail(email.toLowerCase(Locale.ROOT));
        u.setFullName(name == null || name.isBlank() ? email : name);
        u.setRole(Role.FORMATEUR);
        u.setPasswordHash(null);
        u.setMustSetPassword(false); // accès par lien, sans mot de passe
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPlanTier(PlanTier.GRATUIT);
        return u;
    }

    /** Valide une liste de codes contre un catalogue ; renvoie les codes triés selon le catalogue. */
    static String codes(List<String> values, Map<String, String> catalog, String emptyMessage) {
        Set<String> wanted = new HashSet<>();
        for (String v : values == null ? List.<String>of() : values) {
            if (v == null) continue;
            for (String part : v.split(",")) {
                String c = part.trim().toUpperCase(Locale.ROOT);
                if (c.isEmpty()) continue;
                if (!catalog.containsKey(c)) throw bad("Valeur non reconnue : " + clip(part.trim(), 40));
                wanted.add(c);
            }
        }
        if (wanted.isEmpty()) throw bad(emptyMessage);
        return catalog.keySet().stream().filter(wanted::contains).collect(Collectors.joining(","));
    }

    public static Set<String> split(String csv) {
        if (csv == null || csv.isBlank()) return new LinkedHashSet<>();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public static List<String> labels(String csv, Map<String, String> catalog) {
        return split(csv).stream().map(c -> catalog.getOrDefault(c, c)).toList();
    }

    @SuppressWarnings("unchecked")
    static List<String> list(Object o) {
        if (o == null) return List.of();
        if (o instanceof Collection<?> c) return c.stream().map(String::valueOf).toList();
        return List.of(String.valueOf(o));
    }

    static String url(String raw) {
        String u = clean(raw, 300);
        if (u.isEmpty()) return null;
        if (!u.matches("(?i)^https?://[^\\s<>\"']+$")) throw bad("Le lien de profil doit commencer par http:// ou https://");
        return u;
    }

    static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        String[] parts = name.trim().split("\\s+");
        String s = parts[0].substring(0, 1) + (parts.length > 1 ? parts[parts.length - 1].substring(0, 1) : "");
        return s.toUpperCase(Locale.ROOT);
    }

    private static Map<String, String> linked(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return Collections.unmodifiableMap(m);
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }

    static String clean(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\r\\n\\t]+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    static String clip(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() <= max ? t : t.substring(0, max);
    }
}
