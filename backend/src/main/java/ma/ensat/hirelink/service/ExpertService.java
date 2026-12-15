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
    /**
     * Façons d'accompagner : les deux seules qu'un créneau peut réellement accueillir.
     * « Téléphone » et « E-mail » ont été retirés : l'agenda bloque une visio ou une rencontre sur place,
     * et un accompagnement par écrit ne se réserve pas comme une séance.
     */
    public static final Map<String, String> DELIVERY = linked(
            "VISIO", "Visio",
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
    public static final int DEFAULT_MAX_ACTIVE_PACKS = 10;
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
    private final VerificationService verification;
    private final PrepReservationRepository reservations;
    private final SecureRandom random = new SecureRandom();

    @Value("${hirelink.frontend.base-url:http://localhost:5500}")
    private String frontendBase;

    public ExpertService(ExpertApplicationRepository applications, TrainerRepository trainers,
                         TrainerPackRepository trainerPacks, PrepPackRepository packs,
                         ExpertAccessTokenRepository tokens, UserRepository users, CvStorage storage,
                         AuditService audit, NotificationService notifications,
                         ExpertRatingService ratings, ExpertSkillRepository skills,
                         ExpertCalendarService calendar, ExpertMatchingService matching,
                         VerificationService verification, PrepReservationRepository reservations) {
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
        this.verification = verification;
        this.reservations = reservations;
    }

    /* ---------------- inscription directe d'un expert ---------------- */

    /**
     * Fiche expert minimale créée dès l'inscription courte, pour que l'espace expert soit accessible.
     * Le dossier professionnel (présentation, spécialités, preuves) se complète ensuite, à son rythme.
     */
    @Transactional
    public Trainer ensureSelfProfile(User u) {
        if (u == null || u.getRole() != Role.FORMATEUR) throw bad("Compte expert attendu.");
        Trainer t = trainers.findByUser_Id(u.getId()).orElseGet(Trainer::new);
        boolean created = t.getId() == null;
        t.setUser(u);
        t.setFullName(clip(u.getFullName(), 120));
        t.setEmail(u.getEmail());
        t.setPhone(clip(u.getPhone(), 40));
        if (created) {
            t.setStatus("ACTIVE");
            t.setActive(true);
            t.setPublished(false);
            t.setVerificationStatus("PENDING");
        }
        trainers.save(t);
        return t;
    }

    public boolean hasAcceptedCommitment(User u) {
        if (u == null) return false;
        return trainers.findByUser_Id(u.getId()).map(Trainer::isCommitmentAccepted).orElse(false);
    }

    /**
     * Fiche expert d'un compte inscrit avec le rôle expert (FORMATEUR) : profil non publié, en attente de
     * vérification par l'équipe. Les packs choisis sont limités aux domaines déclarés.
     */
    @Transactional
    public Trainer registerSelf(User u, List<String> domains, List<String> methods, String bio, String profileUrl) {
        return registerSelf(u, domains, methods, bio, profileUrl, false);
    }

    @Transactional
    public Trainer registerSelf(User u, List<String> domains, List<String> methods, String bio, String profileUrl,
                                boolean commitmentAccepted) {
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
        if (commitmentAccepted && !t.isCommitmentAccepted()) {
            t.setCommitmentAccepted(true);
            t.setCommitmentAcceptedAt(Instant.now());
        }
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

    /**
     * Vérification par l'équipe d'un expert inscrit. La décision passe uniquement par le centre de
     * vérification : les preuves obligatoires doivent être validées et au moins une spécialité approuvée.
     * Cette route historique ne peut donc plus publier un profil en contournant ces règles.
     */
    @Transactional
    public Map<String, Object> verify(User admin, Long trainerId, boolean approve, String note, Map<String, Object> checks) {
        Trainer t = trainers.findById(trainerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        if (t.getUser() == null) throw bad("Cet expert n'est rattaché à aucun compte.");
        // Retirer une validation déjà accordée ne demande pas de motif ; refuser un profil en attente, si.
        if (!approve && !t.isVerified() && (note == null || note.isBlank())) {
            throw bad("Indiquez la raison du refus : l'expert la verra dans son espace.");
        }
        if (approve) {
            if (!flag(checks, "identity") || !flag(checks, "qualification") || !flag(checks, "experience")) {
                throw bad("Cochez les trois points de vérification (identité, qualification, expérience) avant de valider.");
            }
        }
        String reason = note == null || note.isBlank() ? null : note;
        if (!approve && reason == null) reason = "Validation retirée par l'administration.";
        ma.ensat.hirelink.model.VerificationCase c = verification.ensureCase(t.getUser());
        verification.decideCase(admin, c.getId(), approve ? "APPROVE" : "REJECT", reason, checks);
        Trainer refreshed = trainers.findById(trainerId).orElse(t);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("trainerId", refreshed.getId());
        out.put("verificationStatus", refreshed.getVerificationStatus());
        out.put("published", refreshed.isPublished());
        out.put("packIds", packIdsOf(refreshed.getId()));
        return out;
    }

    /** Un expert ne propose que les packs dont la spécialité correspondante est approuvée. */
    public boolean isPackApprovedFor(Trainer trainer, String packCode) {
        return trainer != null && trainer.getId() != null && packCode != null
                && verification.approvedSpecialtyCodes(trainer.getId()).contains(packCode);
    }

    private static boolean flag(Map<String, Object> checks, String key) {
        Object v = checks == null ? null : checks.get(key);
        return v instanceof Boolean b ? b : v != null && "true".equalsIgnoreCase(String.valueOf(v).trim());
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
        // Une candidature ancienne peut porter des modes retirés depuis : seule compte la façon encore proposée.
        String keptDelivery = retained(a.getDeliveryMethods(), DELIVERY);
        t.setDeliveryMethods(keptDelivery.isEmpty() ? "VISIO" : keptDelivery);
        t.setStatus("ACTIVE");
        t.setActive(true);
        // La candidature validée crée le compte et son dossier de vérification : la publication
        // reste soumise aux preuves validées et aux spécialités approuvées dans le centre.
        t.setVerificationStatus("PENDING");
        t.setPublished(false);
        trainers.save(t);
        if (a.getProofStorage() != null) {
            verification.recordExpertProof(account, "OTHER",
                    a.getProofName() == null ? "Justificatif de candidature" : a.getProofName(),
                    a.getProofStorage(), a.getProofName(), a.getProofSize(), null, Instant.now());
        }
        for (String code : split(t.getDomains())) {
            if (VerificationService.SPECIALTIES.containsKey(code)) {
                verification.requestSpecialty(account, code, "Spécialité déclarée lors de la candidature.");
            }
        }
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
        // L'expert choisit lui-même ses packs ; l'administration peut seulement le retirer d'un pack.
        List<Long> current = packIdsOf(t.getId());
        List<Long> wanted = packIds == null ? List.of() : packIds;
        for (Long id : wanted) {
            if (!current.contains(id)) throw bad("Seul l'expert peut s'inscrire à un pack depuis son espace. L'administration peut uniquement le retirer d'un pack.");
        }
        replacePacks(t, wanted);
        audit.ok("EXPERT_PACKS", admin, "TRAINER", t.getId(), String.valueOf(packIds));
        return Map.of("trainerId", t.getId(), "packIds", packIdsOf(t.getId()));
    }

    /** Remplace les packs d'un expert ; refuse tout pack hors de ses domaines. */
    @org.springframework.beans.factory.annotation.Value("${hirelink.experts.max-packs:3}")
    private int maxPacksSetting = 3;

    /** Nombre maximal de packs par expert (hirelink.experts.max-packs, 3 par défaut). */
    public int maxPacks() { return Math.max(1, maxPacksSetting); }

    void replacePacks(Trainer t, List<Long> packIds) {
        Set<String> domains = split(t.getDomains());
        Set<Long> unique = new LinkedHashSet<>(packIds);
        if (unique.size() > maxPacks()) {
            throw bad("Vous pouvez proposer au maximum " + maxPacks() + " packs.");
        }
        for (Long id : unique) {
            PrepPack p = packs.findById(id).orElseThrow(() -> bad("Pack introuvable"));
            if (!domains.contains(p.getCode())) {
                throw bad("« " + p.getLabel() + " » ne fait pas partie des types d'accompagnement déclarés par cet expert.");
            }
        }
        // Mise à jour par différence, sur les entités gérées : une suppression en masse laissait dans le contexte
        // les lignes déjà chargées, et l'enregistrement suivant ne les réinsérait pas (packs perdus).
        List<TrainerPack> current = trainerPacks.findByTrainerId(t.getId());
        Set<Long> have = new HashSet<>();
        for (TrainerPack tp : current) {
            if (unique.contains(tp.getPackId())) have.add(tp.getPackId());
            else trainerPacks.delete(tp);
        }
        trainerPacks.flush();
        for (Long id : unique) if (!have.contains(id)) trainerPacks.save(new TrainerPack(t.getId(), id));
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
                .filter(Trainer::isVisibleToCandidates)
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
            Set<String> approved = verification.approvedSpecialtyCodes(t.getId());
            List<Long> ids = byTrainer.getOrDefault(t.getId(), List.of()).stream()
                    .filter(activePacks::containsKey)
                    .filter(i -> approved.contains(activePacks.get(i).getCode()))
                    .sorted().toList();
            if (ids.isEmpty()) continue;
            if (packCode != null && ids.stream().noneMatch(i -> packCode.equals(activePacks.get(i).getCode()))) continue;
            Map<String, Object> m = publicProfile(t, skillsBy.getOrDefault(t.getId(), List.of()));
            m.put("packIds", ids);
            m.put("packLabels", ids.stream().map(i -> activePacks.get(i).getLabel()).toList());
            m.put("packCodes", ids.stream().map(i -> activePacks.get(i).getCode()).toList());
            m.put("packs", ids.stream().map(i -> packMap(activePacks.get(i), t.getLeadTimeHours())).toList());
            ExpertRatingService.Summary s = notes.get(t.getId());
            m.put("ratingAverage", s == null ? null : s.average());
            m.put("ratingCount", s == null ? 0 : s.count());
            List<ExpertCalendarService.FreeSlot> free = calendar.bookable(t.getId(), ExpertMatchingService.AVAILABILITY_DAYS);
            m.put("freeSlots14", free.size());
            m.put("nextSlots", free.stream().limit(3).map(this::freeMap).toList());
            out.add(m);
        }
        // Visibilité réduite (2e avertissement) : l'expert reste visible mais après les autres.
        out.sort(Comparator.comparing((Map<String, Object> m) -> Boolean.TRUE.equals(m.get("reducedVisibility"))));
        return out;
    }

    /**
     * Liste vue par un utilisateur : pour un candidat, chaque expert reçoit un score de correspondance (0-100) et
     * ses raisons ; la liste est triée par score et les trois premiers sont marqués « topPick ».
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> expertsFor(User viewer, String domaine, String pack) {
        return expertsFor(viewer, domaine, pack, null);
    }

    /**
     * Meilleur expert publié proposant ce pack, dans l'ordre de pertinence pour le candidat ; null si aucun.
     * Utilisé pour attribuer automatiquement un expert après le paiement, comme annoncé au candidat.
     */
    @Transactional(readOnly = true)
    public Trainer suggestTrainer(User candidate, String packCode) {
        if (packCode == null || packCode.isBlank()) return null;
        List<Map<String, Object>> list = expertsByRelevance(candidate, null, packCode);
        for (Map<String, Object> m : list) {
            if (Boolean.TRUE.equals(m.get("full"))) continue;
            if (!Boolean.TRUE.equals(m.get("bookable"))) continue;
            Object id = m.get("id");
            if (id instanceof Number n) return trainers.findById(n.longValue()).orElse(null);
        }
        return null;
    }

    /** Note affichée : la moyenne réelle, ou aucune note tant que le premier avis n'est pas donné (mention « Nouveau »). */
    static void displayStars(Map<String, Object> m) {
        Object avg = m.get("ratingAverage");
        int count = m.get("ratingCount") instanceof Number n ? n.intValue() : 0;
        boolean fresh = count == 0 || avg == null;
        m.put("stars", fresh ? null : ((Number) avg).doubleValue());
        m.put("isNew", fresh);
    }

    /**
     * Tri par défaut : pertinence pour le pack choisi (spécialité, domaine, profil du candidat) ;
     * {@code sort=stars} trie par note réelle puis par nombre d'avis, les experts sans avis en dernier.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> expertsFor(User viewer, String domaine, String pack, String sort) {
        List<Map<String, Object>> raw = expertsByRelevance(viewer, domaine, pack);
        raw.forEach(ExpertService::displayStars);
        if (!"stars".equalsIgnoreCase(sort == null ? "" : sort.trim())) return raw;
        List<Map<String, Object>> byStars = new ArrayList<>(raw);
        byStars.sort(Comparator.comparingDouble((Map<String, Object> m) ->
                        m.get("stars") == null ? -1.0 : ((Number) m.get("stars")).doubleValue()).reversed()
                .thenComparing(Comparator.comparingInt((Map<String, Object> m) -> ((Number) m.get("ratingCount")).intValue()).reversed())
                .thenComparing(m -> Boolean.TRUE.equals(m.get("reducedVisibility"))));
        return byStars;
    }

    private List<Map<String, Object>> expertsByRelevance(User viewer, String domaine, String pack) {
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
                .thenComparing(m -> Boolean.TRUE.equals(m.get("reducedVisibility")))
                .thenComparing(m -> String.valueOf(m.get("fullName"))));
        int picks = 0;
        for (Map<String, Object> m : sorted) {
            boolean top = !Boolean.TRUE.equals(m.get("reducedVisibility")) && picks < 3;
            if (top) picks++;
            m.put("topPick", top);
        }
        return sorted;
    }

    /** Fiche détaillée d'un expert publié : profil, packs, avis (répartition et derniers commentaires), créneaux libres. */
    @Transactional(readOnly = true)
    public Map<String, Object> publishedExpert(Long id, User viewer) {
        Trainer t = trainers.findById(id).filter(Trainer::isVisibleToCandidates)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable"));
        Set<String> approved = verification.approvedSpecialtyCodes(t.getId());
        List<PrepPack> offered = packIdsOf(t.getId()).stream().map(packs::findById).flatMap(Optional::stream)
                .filter(PrepPack::isActive).filter(p -> approved.contains(p.getCode()))
                .sorted(Comparator.comparingInt(PrepPack::getSortOrder)).toList();
        if (offered.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Expert introuvable");
        Map<String, Object> m = publicProfile(t, skills.findByTrainerIdOrderBySortOrderAsc(t.getId()));
        m.put("packIds", offered.stream().map(PrepPack::getId).toList());
        m.put("packLabels", offered.stream().map(PrepPack::getLabel).toList());
        m.put("packCodes", offered.stream().map(PrepPack::getCode).toList());
        m.put("packs", offered.stream().map(p -> packMap(p, t.getLeadTimeHours())).toList());
        Map<String, Object> reviews = ratings.publicReviews(t.getId(), 10);
        m.put("ratingAverage", reviews.get("average"));
        m.put("ratingCount", reviews.get("count"));
        m.put("reviews", reviews);
        displayStars(m);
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

    /** Plafond de charge de l'expert : le sien s'il l'a fixé, sinon le plafond plateforme. */
    public int effectiveMaxActivePacks(Trainer t) {
        return t.getMaxActivePacks() == null ? DEFAULT_MAX_ACTIVE_PACKS : t.getMaxActivePacks();
    }

    /** Candidats réellement engagés (montant bloqué ou débité) auprès de l'expert. */
    public long activeCandidates(Long trainerId) {
        return reservations.countActiveCandidates(trainerId);
    }

    /** Vrai si l'expert ne peut plus prendre de nouveau candidat. */
    public boolean isFull(Trainer t) {
        return activeCandidates(t.getId()) >= effectiveMaxActivePacks(t);
    }

    /** Vrai si un candidat qui n'est pas déjà accompagné ne pourrait pas être ajouté. */
    public boolean isFullFor(Trainer t, Long candidateId) {
        if (candidateId == null) return isFull(t);
        return reservations.countActiveCandidatesExcluding(t.getId(), candidateId) >= effectiveMaxActivePacks(t);
    }

    public Map<String, Object> publicProfile(Trainer t, List<ExpertSkill> skillRows) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("fullName", t.getFullName());
        m.put("initials", initials(t.getFullName()));
        m.put("headline", t.getHeadline());
        m.put("bio", t.getBio());
        m.put("availability", t.getStatus() == null ? "ACTIVE" : t.getStatus());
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
        m.put("leadTimeHours", t.getLeadTimeHours());
        m.put("effectiveLeadTimeHours", ExpertCalendarService.effectiveLeadHours(null, t.getLeadTimeHours()));
        int cap = effectiveMaxActivePacks(t);
        long seats = activeCandidates(t.getId());
        m.put("maxActivePacks", cap);
        m.put("activePacks", seats);
        m.put("remainingSlots", Math.max(0, cap - seats));
        m.put("full", seats >= cap);
        m.put("reducedVisibility", t.isReducedVisibility());
        m.put("suspended", t.isSuspended());
        m.put("bookable", calendar.isBookable(t));
        m.put("weeklyOpenMinutes", calendar.weeklyOpenMinutes(t.getId()));
        m.put("minWeeklyMinutes", calendar.minWeeklyMinutes());
        m.put("certifications", lines(t.getCertifications()));
        m.put("interests", t.getInterests() == null ? List.of() : List.of(t.getInterests().split("\\s*,\\s*")));
        m.put("experience", t.getExperienceSummary());
        m.put("education", lines(t.getEducation()));
        m.put("skills", skillRows.stream().map(s -> {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("name", s.getName());
            sm.put("category", s.getCategory());
            sm.put("level", s.getLevel());
            return sm;
        }).toList());
        return m;
    }

    private Map<String, Object> packMap(PrepPack p, Integer expertLeadHours) {
        Map<String, Object> pm = new LinkedHashMap<>();
        pm.put("id", p.getId());
        pm.put("code", p.getCode());
        pm.put("label", p.getLabel());
        pm.put("priceTtcMad", p.getPriceTtcMad());
        pm.put("leadTimeHours", ExpertCalendarService.effectiveLeadHours(p.getLeadTimeHours(), expertLeadHours));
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
        if (t.getPhotoStorage() == null || !(own || admin || t.isVisibleToCandidates())) {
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
            String bio = plain(str(body.get("bio")), 1501);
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
        if (body.containsKey("headline")) t.setHeadline(clip(clean(plain(str(body.get("headline")), 400), 160), 160));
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
        if (body.containsKey("interests")) {
            List<String> items = new ArrayList<>();
            for (String v : str(plain(str(body.get("interests")), 500)).split("[,;\\n]")) {
                String x = clean(v, 60);
                if (!x.isEmpty() && items.stream().noneMatch(x::equalsIgnoreCase)) items.add(x);
            }
            if (items.size() > MAX_INTERESTS) throw bad(MAX_INTERESTS + " centres d'intérêt maximum.");
            t.setInterests(items.isEmpty() ? null : String.join(", ", items));
        }
        if (body.containsKey("experience")) {
            String v = plain(str(body.get("experience")), 2001);
            if (v.length() > 2000) throw bad("Le parcours professionnel fait au plus 2 000 caractères.");
            t.setExperienceSummary(v.isEmpty() ? null : v);
        }
        if (body.containsKey("education")) {
            List<String> rows = new ArrayList<>();
            for (String v : plain(str(body.get("education")), 5000).split("\\n")) {
                String x = clean(v, 190);
                if (!x.isEmpty()) rows.add(x);
            }
            if (rows.size() > MAX_EDUCATION) throw bad(MAX_EDUCATION + " formations maximum.");
            String joined = String.join("\n", rows);
            if (joined.length() > 1000) throw bad("Les formations font au plus 1 000 caractères.");
            t.setEducation(rows.isEmpty() ? null : joined);
        }
        if (body.containsKey("availability")) {
            // ACTIVE : visible et réservable ; BUSY : visible, signalé « Agenda chargé » ; INACTIVE : en pause, masqué.
            String a = str(body.get("availability")).trim().toUpperCase(Locale.ROOT);
            if (!Set.of("ACTIVE", "BUSY", "INACTIVE").contains(a)) throw bad("Disponibilité invalide.");
            t.setStatus(a);
        }
        if (body.containsKey("leadTimeHours")) {
            // Préavis de préparation de l'expert : au moins le plancher plateforme, au plus une semaine.
            String raw = str(body.get("leadTimeHours")).trim();
            if (raw.isEmpty() || "null".equals(raw)) {
                t.setLeadTimeHours(null);
            } else {
                int hours;
                try { hours = Integer.parseInt(raw); } catch (NumberFormatException e) { throw bad("Préavis invalide : indiquez un nombre d'heures."); }
                if (hours < ExpertCalendarService.LEAD_TIME.toHours() || hours > ExpertCalendarService.MAX_LEAD_HOURS) {
                    throw bad("Le préavis doit être compris entre " + ExpertCalendarService.LEAD_TIME.toHours()
                            + " et " + ExpertCalendarService.MAX_LEAD_HOURS + " heures.");
                }
                t.setLeadTimeHours(hours);
            }
        }
        if (body.containsKey("maxActivePacks")) {
            // L'expert peut baisser son plafond de charge, jamais dépasser le plafond plateforme.
            String raw = str(body.get("maxActivePacks")).trim();
            if (raw.isEmpty() || "null".equals(raw)) {
                t.setMaxActivePacks(null);
            } else {
                int n;
                try { n = Integer.parseInt(raw); } catch (NumberFormatException e) { throw bad("Plafond de charge invalide : indiquez un nombre de candidats."); }
                if (n < 1 || n > DEFAULT_MAX_ACTIVE_PACKS) {
                    throw bad("Le plafond de charge doit être compris entre 1 et " + DEFAULT_MAX_ACTIVE_PACKS + " candidats simultanés.");
                }
                t.setMaxActivePacks(n);
            }
        }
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
        Set<String> approvedCodes = verification.approvedSpecialtyCodes(t.getId());
        List<Map<String, Object>> myPacks = new ArrayList<>();
        for (Long id : packIdsOf(t.getId())) {
            packs.findById(id).ifPresent(p -> {
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("id", p.getId());
                pm.put("code", p.getCode());
                pm.put("label", p.getLabel());
                pm.put("approved", approvedCodes.contains(p.getCode()));
                pm.put("priceTtcMad", p.getPriceTtcMad());
                pm.put("expertSharePct", p.getExpertSharePct());
                pm.put("expertShareMad", PrepEarningService.expertShare(java.math.BigDecimal.valueOf(p.getPriceTtcMad()), p.getExpertSharePct()));
                pm.put("leadTimeHours", ExpertCalendarService.effectiveLeadHours(p.getLeadTimeHours(), t.getLeadTimeHours()));
                myPacks.add(pm);
            });
        }
        m.put("packs", myPacks);
        m.put("approvedPackCodes", myPacks.stream()
                .filter(pm -> Boolean.TRUE.equals(pm.get("approved")))
                .map(pm -> String.valueOf(pm.get("code"))).toList());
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
            pm.put("leadTimeHours", ExpertCalendarService.effectiveLeadHours(p.getLeadTimeHours(), t.getLeadTimeHours()));
            catalog.add(pm);
        }
        m.put("packCatalog", catalog);
        m.put("verificationStatus", t.getVerificationStatus());
        String caseStatus = verification.expertCaseStatus(t.getUser());
        m.put("verificationCaseStatus", caseStatus);
        m.put("verificationNote", caseStatus != null && Set.of("REJECTED", "SUSPENDED", "CHANGES_REQUESTED").contains(caseStatus)
                ? t.getVerificationNote() : null);
        m.put("domainCatalog", DOMAINS);
        m.put("deliveryCatalog", DELIVERY);
        m.put("proofKinds", ExpertProofService.KINDS);
        m.put("proofRequirements", ExpertProofService.REQUIRED_DOCUMENTS);
        m.put("linkProofKinds", VerificationService.LINK_PROOF_KINDS);
        m.put("sectorCatalog", SECTORS);
        m.put("languageCatalog", LANGUAGES);
        m.put("languageLevels", LANGUAGE_LEVELS);
        m.put("expertSharePct", PrepEarningService.EXPERT_SHARE_PCT);
        m.put("maxPacks", maxPacks());
        m.put("defaultMaxActivePacks", DEFAULT_MAX_ACTIVE_PACKS);
        m.put("active", t.isActive());
        m.put("visibleToCandidates", t.isVisibleToCandidates());
        m.put("commitmentAccepted", t.isCommitmentAccepted());
        m.put("commitmentAcceptedAt", t.getCommitmentAcceptedAt());
        m.put("penaltyStrikes", t.getPenaltyStrikes());
        m.put("suspended", t.isSuspended());
        m.put("suspendedAt", t.getSuspendedAt());
        m.put("reducedVisibility", t.isReducedVisibility());
        m.put("interestsText", t.getInterests() == null ? "" : t.getInterests());
        m.put("educationText", t.getEducation() == null ? "" : t.getEducation());
        m.put("certificationsText", t.getCertifications() == null ? "" : t.getCertifications());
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

    /** Libellés d'une liste de codes, dans l'ordre du catalogue. Un code retiré du catalogue n'est plus montré. */
    public static List<String> labels(String csv, Map<String, String> catalog) {
        return split(csv).stream().filter(catalog::containsKey).map(catalog::get).toList();
    }

    /** Codes d'une ligne ancienne qui sont encore proposés aujourd'hui, dans l'ordre du catalogue. */
    static String retained(String csv, Map<String, String> catalog) {
        Set<String> present = split(csv);
        return catalog.keySet().stream().filter(present::contains).collect(Collectors.joining(","));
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

    static final int MAX_INTERESTS = 12;
    static final int MAX_EDUCATION = 8;

    /** Texte brut saisi par l'expert : balises HTML et caractères de contrôle retirés, chevrons supprimés, sauts de ligne conservés. */
    static String plain(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("(?s)<[^>]*>", " ").replace("<", "").replaceAll("(?m)(?<=[^\\n])>", "")
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "")
                .replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[ \\t]+", " ").replaceAll("\n{3,}", "\n\n").trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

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
