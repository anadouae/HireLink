package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.model.VerificationDecision;
import ma.ensat.hirelink.model.VerificationEvidence;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationDecisionRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Centre de vérification commun aux recruteurs et aux experts.
 *
 * Le dossier ({@link VerificationCase}) porte un statut propre. Il ne remplace pas les autres états :
 * compte actif, e-mail vérifié, profil candidat, organisation vérifiée, représentant autorisé,
 * spécialité approuvée, visibilité publique. Les anciens indicateurs restent synchronisés pour
 * que les écrans existants continuent de fonctionner pendant la bascule.
 */
@Service
public class VerificationService {

    public static final String RECRUITER = "RECRUITER";
    public static final String EXPERT = "EXPERT";

    public static final String NOT_STARTED = "NOT_STARTED";
    public static final String DRAFT = "DRAFT";
    public static final String PENDING = "PENDING";
    public static final String CHANGES_REQUESTED = "CHANGES_REQUESTED";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String SUSPENDED = "SUSPENDED";

    public static final String FOURNI = "FOURNI";
    public static final String EN_COURS_DE_VERIFICATION = "EN_COURS_DE_VERIFICATION";
    public static final String VALIDE = "VALIDE";
    public static final String REFUSE = "REFUSE";
    public static final String EXPIRE = "EXPIRE";
    /** Version reprise par un dépôt plus récent : elle reste lisible dans l'historique mais ne compte plus. */
    public static final String REMPLACE = "REMPLACE";

    /** Spécialités réellement proposables : elles correspondent aux packs existants, sans nouveau tarif. */
    public static final Map<String, String> SPECIALTIES = Map.of(
            "CV", "CV optimisé ATS",
            "LINKEDIN", "Optimisation LinkedIn",
            "ENTRETIEN", "Préparation aux entretiens",
            "COMPLET", "Accompagnement au premier emploi");

    /** Ordre d'affichage des types de preuve : le catalogue est sérialisé tel quel, sa lecture doit rester stable. */
    static final List<String> KIND_ORDER = List.of("IDENTITY", "DIPLOMA", "CERTIFICATION", "WORK_ATTESTATION",
            "TRAINING_ATTESTATION", "REFERENCE", "PORTFOLIO", "LINKEDIN", "CHARTER_ACCEPTANCE", "RIB",
            "ORG_REGISTRATION", "FISCAL_STATUS", "REPRESENTATION_MANDATE", "PROFESSIONAL_EMAIL", "OTHER");
    /** Types de preuves acceptés. Le diplôme n'est jamais imposé : chaque preuve répond à une finalité. */
    public static final Map<String, String> KINDS;

    static {
        Map<String, String> ordered = new LinkedHashMap<>();
        ordered.put("IDENTITY", "Pièce d'identité");
        ordered.put("DIPLOMA", "Diplôme");
        ordered.put("CERTIFICATION", "Certification professionnelle");
        ordered.put("WORK_ATTESTATION", "Attestation de travail");
        ordered.put("TRAINING_ATTESTATION", "Attestation de formation");
        ordered.put("REFERENCE", "Référence professionnelle");
        ordered.put("PORTFOLIO", "Portfolio ou réalisation");
        ordered.put("LINKEDIN", "Profil LinkedIn");
        ordered.put("ORG_REGISTRATION", "Registre ou identifiant légal de l'organisation");
        ordered.put("FISCAL_STATUS", "Attestation de statut fiscal de l'organisation");
        ordered.put("REPRESENTATION_MANDATE", "Mandat ou autorisation de représenter l'organisation");
        ordered.put("PROFESSIONAL_EMAIL", "Preuve d'e-mail professionnel");
        ordered.put("RIB", "Relevé d'identité bancaire (paiement)");
        ordered.put("CHARTER_ACCEPTANCE", "Charte d'accompagnement acceptée");
        ordered.put("OTHER", "Autre justificatif");
        if (!ordered.keySet().equals(new java.util.LinkedHashSet<>(KIND_ORDER))) {
            throw new IllegalStateException("Catalogue de justificatifs et ordre d'affichage divergents.");
        }
        KINDS = java.util.Collections.unmodifiableMap(ordered);
    }

    private static final Set<String> SCOPES = Set.of("CASE", "ORGANIZATION", "REPRESENTATIVE", "SPECIALTY");
    /**
     * Portées où un type de preuve a un sens. Un RIB ne prouve pas l'existence d'une organisation et
     * un registre n'autorise personne à représenter qui que ce soit : le serveur refuse l'incohérence.
     */
    private static final Map<String, Set<String>> KIND_SCOPES = Map.ofEntries(
            Map.entry("IDENTITY", Set.of("CASE")),
            Map.entry("CHARTER_ACCEPTANCE", Set.of("CASE")),
            Map.entry("RIB", Set.of("CASE")),
            Map.entry("DIPLOMA", Set.of("CASE", "SPECIALTY")),
            Map.entry("CERTIFICATION", Set.of("CASE", "SPECIALTY")),
            Map.entry("WORK_ATTESTATION", Set.of("CASE", "SPECIALTY")),
            Map.entry("TRAINING_ATTESTATION", Set.of("CASE", "SPECIALTY")),
            Map.entry("REFERENCE", Set.of("CASE", "SPECIALTY")),
            Map.entry("PORTFOLIO", Set.of("CASE", "SPECIALTY")),
            Map.entry("LINKEDIN", Set.of("CASE", "SPECIALTY")),
            Map.entry("ORG_REGISTRATION", Set.of("ORGANIZATION")),
            Map.entry("FISCAL_STATUS", Set.of("ORGANIZATION")),
            Map.entry("REPRESENTATION_MANDATE", Set.of("REPRESENTATIVE")),
            Map.entry("PROFESSIONAL_EMAIL", Set.of("ORGANIZATION", "REPRESENTATIVE")),
            Map.entry("OTHER", SCOPES));
    /**
     * Preuves qui étayent réellement une spécialité. L'identité, le RIB et la charte sont exigés du
     * dossier mais ne disent rien d'une compétence : ils ne peuvent jamais approuver une spécialité.
     */
    public static final Map<String, Set<String>> SPECIALTY_PROOF_KINDS = Map.of(
            "CV", Set.of("DIPLOMA", "CERTIFICATION", "TRAINING_ATTESTATION", "REFERENCE", "PORTFOLIO"),
            "LINKEDIN", Set.of("LINKEDIN", "PORTFOLIO", "CERTIFICATION", "WORK_ATTESTATION", "REFERENCE"),
            "ENTRETIEN", Set.of("DIPLOMA", "CERTIFICATION", "WORK_ATTESTATION", "TRAINING_ATTESTATION",
                    "REFERENCE", "PORTFOLIO"),
            "COMPLET", Set.of("DIPLOMA", "CERTIFICATION", "WORK_ATTESTATION", "TRAINING_ATTESTATION",
                    "REFERENCE", "PORTFOLIO"));
    /** Types dont la preuve EST une page publique : le lien tient lieu de document. Liste, donc ordre stable publié au front. */
    public static final List<String> LINK_PROOF_KINDS = List.of("LINKEDIN", "PORTFOLIO");
    /** Types où seul le fichier compte : un lien vers un RIB ou une attestation ne vérifie rien. */
    public static final Set<String> DOCUMENT_ONLY_KINDS = Set.of("RIB", "IDENTITY", "ORG_REGISTRATION",
            "FISCAL_STATUS", "REPRESENTATION_MANDATE", "CHARTER_ACCEPTANCE");
    /** Un RIB ne se montre ni au recruteur ni au candidat : l'administration seule le consulte, et la lecture est tracée. */
    public static final String RIB_KIND = "RIB";
    /**
     * Règles publiées au front : mêmes clés que {@link #KINDS}, dans le même ordre, valeurs triées.
     * Un ensemble laissé tel quel sortirait dans un ordre aléatoire d'une requête à l'autre.
     */
    private static Map<String, List<String>> ordered(Map<String, Set<String>> source) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String kind : KIND_ORDER) {
            Set<String> values = source.get(kind);
            if (values != null && !values.isEmpty()) out.put(kind, values.stream().sorted().toList());
        }
        return out;
    }

    private static final int MAX_BYTES = 5_000_000;
    private static final int MAX_EVIDENCE = 20;

    private final VerificationCaseRepository cases;
    private final VerificationEvidenceRepository evidence;
    private final VerificationDecisionRepository decisions;
    private final VerificationSpecialtyRepository specialties;
    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final TrainerRepository trainers;
    private final CvStorage storage;
    private final AuditService audit;
    private final NotificationService notifications;

    public VerificationService(VerificationCaseRepository cases, VerificationEvidenceRepository evidence,
                               VerificationDecisionRepository decisions, VerificationSpecialtyRepository specialties,
                               UserRepository users, OrganizationRepository organizations,
                               MembershipRepository memberships, TrainerRepository trainers,
                               CvStorage storage, AuditService audit, NotificationService notifications) {
        this.cases = cases;
        this.evidence = evidence;
        this.decisions = decisions;
        this.specialties = specialties;
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.trainers = trainers;
        this.storage = storage;
        this.audit = audit;
        this.notifications = notifications;
    }

    /* ------------------------------------------------------------------ dossier et espace privé */

    @Transactional
    public VerificationCase ensureCase(User user) {
        String type = typeOf(user);
        Optional<VerificationCase> existing = cases.findByUserIdAndCaseType(user.getId(), type);
        if (existing.isPresent()) {
            VerificationCase c = existing.get();
            attachSubject(c, user);
            return c;
        }
        VerificationCase c = new VerificationCase();
        c.setUserId(user.getId());
        c.setCaseType(type);
        c.setStatus(NOT_STARTED);
        attachSubject(c, user);
        cases.save(c);
        return c;
    }

    private void attachSubject(VerificationCase c, User user) {
        if (RECRUITER.equals(c.getCaseType()) && c.getOrganizationId() == null) {
            memberships.findByUserIdAndActiveTrue(user.getId()).stream().findFirst()
                    .map(Membership::getOrganization)
                    .ifPresent(o -> c.setOrganizationId(o.getId()));
        }
        if (EXPERT.equals(c.getCaseType()) && c.getTrainerId() == null) {
            trainers.findByUser_Id(user.getId()).ifPresent(t -> c.setTrainerId(t.getId()));
        }
    }

    private static String typeOf(User user) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Non authentifié");
        if (user.getRole() == Role.RECRUTEUR) return RECRUITER;
        if (user.getRole() == Role.FORMATEUR) return EXPERT;
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La vérification professionnelle concerne les comptes recruteur et expert.");
    }

    @Transactional
    public Map<String, Object> myOverview(User user) {
        VerificationCase c = ensureCase(user);
        cases.save(c);
        Map<String, Object> out = caseView(c, true);
        out.put("evidence", evidenceViews(evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())));
        out.put("history", decisions.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream().map(this::decisionView).toList());
        if (EXPERT.equals(c.getCaseType())) {
            out.put("specialties", specialtyViews(c));
            out.put("specialtyCatalog", SPECIALTIES);
            out.put("kindCatalog", KINDS);
            out.put("kindScopes", ordered(KIND_SCOPES));
            out.put("specialtyProofKinds", ordered(SPECIALTY_PROOF_KINDS));
            out.put("linkProofKinds", LINK_PROOF_KINDS);
        }
        if (RECRUITER.equals(c.getCaseType())) {
            out.put("organization", organizationView(c));
            out.put("kindCatalog", KINDS);
            out.put("kindScopes", ordered(KIND_SCOPES));
            out.put("linkProofKinds", LINK_PROOF_KINDS);
        }
        out.put("progress", progress(c));
        out.put("nextAction", nextAction(c));
        return out;
    }

    @Transactional
    public Map<String, Object> submit(User user) {
        VerificationCase c = ensureCase(user);
        String previous = c.getStatus();
        if (APPROVED.equals(previous)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Votre dossier est déjà approuvé.");
        }
        if (SUSPENDED.equals(previous)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Votre vérification est suspendue : une nouvelle soumission est impossible tant que l'administration ne l'a pas réactivée.");
        }
        List<String> missing = missingForSubmission(c, user);
        if (!missing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dossier incomplet : " + String.join(", ", missing) + ".");
        }
        c.setSubmittedAt(Instant.now());
        c.setStatus(PENDING);
        c.setDecisionNote(null);
        cases.save(c);
        record(c, null, null, user, "SUBMITTED", previous, PENDING, null, null);
        audit.ok("VERIFICATION_SUBMITTED", user, "VERIFICATION", c.getId(), c.getCaseType());
        notifyAdmins(c, "Dossier " + (EXPERT.equals(c.getCaseType()) ? "expert" : "recruteur") + " à vérifier",
                user.getFullName() + " a soumis son dossier de vérification.");
        return myOverview(user);
    }

    /**
     * Une preuve compte pour le dossier tant qu'elle n'est ni refusée, ni expirée, ni reprise par une version
     * plus récente : la version remplacée reste lisible dans l'historique mais ne prouve plus rien.
     */
    private static boolean usable(VerificationEvidence e) {
        return !REFUSE.equals(e.getStatus()) && !EXPIRE.equals(e.getStatus()) && !REMPLACE.equals(e.getStatus())
                && !expired(e);
    }

    private static boolean expired(VerificationEvidence e) {
        return e.getExpiresAt() != null && !e.getExpiresAt().isAfter(Instant.now());
    }

    private List<String> missingForSubmission(VerificationCase c, User user) {
        List<String> missing = new ArrayList<>();
        if (RECRUITER.equals(c.getCaseType())) {
            Organization org = organizationOf(c);
            if (org == null || org.getName() == null || org.getName().trim().length() < 2 || "Organisation".equalsIgnoreCase(org.getName().trim())) {
                missing.add("le nom de votre organisation");
            }
            if (org != null && (org.getIce() == null || org.getIce().isBlank()) && (org.getWebsite() == null || org.getWebsite().isBlank())) {
                missing.add("un identifiant légal ou un site officiel");
            }
            List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
            boolean exists = proofs.stream().anyMatch(e -> "ORGANIZATION".equals(e.getScope()) && usable(e));
            boolean represents = proofs.stream().anyMatch(e -> "REPRESENTATIVE".equals(e.getScope()) && usable(e));
            if (!exists) missing.add("une preuve d'existence de l'organisation");
            if (!represents) missing.add("une preuve d'autorisation de vous représenter");
        } else {
            Trainer t = trainerOf(c);
            if (t == null || t.getBio() == null || t.getBio().trim().length() < 40) {
                missing.add("votre présentation professionnelle (40 caractères minimum)");
            }
            if (t == null || t.getDomains() == null || t.getDomains().isBlank()) {
                missing.add("au moins une spécialité");
            }
            if (specialties.findByTrainerIdOrderBySpecialtyCodeAsc(c.getTrainerId()).isEmpty()) {
                missing.add("au moins une spécialité à vérifier");
            }
            List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
            boolean identity = proofs.stream().anyMatch(e -> "IDENTITY".equals(e.getKind()) && usable(e));
            boolean competence = proofs.stream().anyMatch(e -> !"IDENTITY".equals(e.getKind()) && usable(e));
            if (!identity) missing.add("une preuve d'identité");
            if (!competence) {
                missing.add("une preuve de compétence (diplôme pertinent, certification, attestation, référence, portfolio ou évaluation)");
            }
        }
        return missing;
    }

    /**
     * Pour approuver un dossier, chaque preuve obligatoire doit avoir été validée par l'administration et
     * ne pas être expirée : un simple dépôt (FOURNI) ou une preuve refusée ne suffit jamais.
     */
    private List<String> approvalBlocks(VerificationCase c) {
        List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
        List<String> blocks = new ArrayList<>();
        if (RECRUITER.equals(c.getCaseType())) {
            if (proofs.stream().noneMatch(e -> "ORGANIZATION".equals(e.getScope()) && VALIDE.equals(e.getStatus()) && !expired(e))) {
                blocks.add("l'existence de l'organisation n'a pas de preuve validée");
            }
            if (proofs.stream().noneMatch(e -> "REPRESENTATIVE".equals(e.getScope()) && VALIDE.equals(e.getStatus()) && !expired(e))) {
                blocks.add("l'autorisation du représentant n'a pas de preuve validée");
            }
        } else {
            if (proofs.stream().noneMatch(e -> "IDENTITY".equals(e.getKind()) && VALIDE.equals(e.getStatus()) && !expired(e))) {
                blocks.add("la preuve d'identité n'est pas validée");
            }
            if (proofs.stream().noneMatch(e -> !"IDENTITY".equals(e.getKind()) && VALIDE.equals(e.getStatus()) && !expired(e))) {
                blocks.add("la preuve de compétence n'est pas validée");
            }
        }
        return blocks;
    }

    private Map<String, Object> progress(VerificationCase c) {
        List<Map<String, Object>> steps = new ArrayList<>();
        int done = 0;
        if (RECRUITER.equals(c.getCaseType())) {
            Organization org = organizationOf(c);
            boolean named = org != null && org.getName() != null && org.getName().trim().length() >= 2
                    && !"Organisation".equalsIgnoreCase(org.getName().trim());
            boolean legal = org != null && ((org.getIce() != null && !org.getIce().isBlank())
                    || (org.getWebsite() != null && !org.getWebsite().isBlank()));
            List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
            boolean exists = proofs.stream().anyMatch(e -> "ORGANIZATION".equals(e.getScope()) && usable(e));
            boolean represents = proofs.stream().anyMatch(e -> "REPRESENTATIVE".equals(e.getScope()) && usable(e));
            if (named) done += 25;
            if (legal) done += 25;
            if (exists) done += 25;
            if (represents) done += 25;
            steps.add(step("Informations de l'organisation", named));
            steps.add(step("Identifiant légal ou site officiel", legal));
            steps.add(step("Preuve d'existence de l'organisation", exists));
            steps.add(step("Autorisation de vous représenter", represents));
        } else {
            Trainer t = trainerOf(c);
            boolean profile = t != null && t.getBio() != null && t.getBio().trim().length() >= 40;
            boolean domains = t != null && t.getDomains() != null && !t.getDomains().isBlank();
            boolean spec = c.getTrainerId() != null && !specialties.findByTrainerIdOrderBySpecialtyCodeAsc(c.getTrainerId()).isEmpty();
            List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
            boolean identity = proofs.stream().anyMatch(e -> "IDENTITY".equals(e.getKind()) && usable(e));
            boolean competence = proofs.stream().anyMatch(e -> !"IDENTITY".equals(e.getKind()) && usable(e));
            if (profile) done += 20;
            if (domains) done += 20;
            if (spec) done += 20;
            if (identity) done += 20;
            if (competence) done += 20;
            steps.add(step("Présentation professionnelle", profile));
            steps.add(step("Domaines d'accompagnement", domains));
            steps.add(step("Spécialités à vérifier", spec));
            steps.add(step("Preuve d'identité", identity));
            steps.add(step("Preuve de compétence", competence));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("percent", Math.min(100, done));
        m.put("steps", steps);
        return m;
    }

    private static Map<String, Object> step(String label, boolean done) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("done", done);
        return m;
    }

    private String nextAction(VerificationCase c) {
        return switch (c.getStatus()) {
            case APPROVED -> "Votre dossier est approuvé. Tenez vos justificatifs à jour.";
            case PENDING -> "Votre dossier est en cours d'examen par l'équipe HireLink.";
            case CHANGES_REQUESTED -> "Une correction est demandée. Remplacez uniquement les éléments concernés, puis soumettez à nouveau.";
            case REJECTED -> "Votre dossier n'a pas été retenu. Consultez le motif, puis soumettez un nouveau dossier si votre situation évolue.";
            case SUSPENDED -> "Votre vérification est suspendue. Contactez le support pour connaître la suite.";
            default -> "Complétez votre dossier, puis soumettez-le pour vérification.";
        };
    }

    /* ------------------------------------------------------------------ preuves */

    @Transactional
    public Map<String, Object> addEvidence(User user, String kind, String label, String purpose, String scope,
                                           String specialtyCode, String url, MultipartFile file) {
        return addEvidence(user, kind, label, purpose, scope, specialtyCode, url, file, null);
    }

    /**
     * Dépôt d'une preuve. Le document est obligatoire : un lien ne vérifie rien, sauf pour les types dont la
     * preuve EST une page publique (profil LinkedIn, portfolio). `replacesId` archive la version précédente —
     * elle passe à « REMPLACE » et reste lisible — au lieu de l'effacer, pour garder l'historique côté
     * expert et côté administration.
     */
    @Transactional
    public Map<String, Object> addEvidence(User user, String kind, String label, String purpose, String scope,
                                           String specialtyCode, String url, MultipartFile file, Long replacesId) {
        VerificationCase c = ensureCase(user);
        String k = kind == null ? "" : kind.trim().toUpperCase(Locale.ROOT);
        if (!KINDS.containsKey(k)) throw bad("Type de justificatif inconnu.");
        String kindName = KINDS.get(k);
        String sc = scope == null || scope.isBlank() ? "CASE" : scope.trim().toUpperCase(Locale.ROOT);
        if (!SCOPES.contains(sc)) throw bad("Portée de justificatif invalide.");
        if (!KIND_SCOPES.get(k).contains(sc)) {
            throw bad("« " + kindName + " » ne peut pas justifier " + scopeLabel(sc)
                    + ". Choisissez la portée proposée pour ce type.");
        }
        if (RIB_KIND.equals(k) && !EXPERT.equals(c.getCaseType())) {
            throw bad("Le relevé d'identité bancaire concerne uniquement le versement des experts.");
        }
        String l = label == null ? "" : label.trim();
        if (l.length() < 3) throw bad("Donnez un intitulé d'au moins 3 caractères.");
        if (l.length() > 200) l = l.substring(0, 200);
        String code = null;
        if (specialtyCode != null && !specialtyCode.isBlank()) {
            code = specialtyCode.trim().toUpperCase(Locale.ROOT);
            if (!SPECIALTIES.containsKey(code)) throw bad("Spécialité inconnue.");
            if (!"SPECIALTY".equals(sc)) throw bad("Précisez la portée « spécialité » pour rattacher ce justificatif à " + code + ".");
            if (!SPECIALTY_PROOF_KINDS.getOrDefault(code, Set.of()).contains(k)) {
                throw bad("« " + kindName + " » n'étaye pas la spécialité « " + SPECIALTIES.get(code)
                        + " ». Déposez un diplôme, une certification, une attestation, une référence ou un portfolio.");
            }
            if (EXPERT.equals(c.getCaseType()) && c.getTrainerId() != null
                    && specialties.findByTrainerIdAndSpecialtyCode(c.getTrainerId(), code).isEmpty()) {
                throw bad("Ajoutez d'abord cette spécialité à votre dossier.");
            }
        } else if ("SPECIALTY".equals(sc)) {
            throw bad("Choisissez la spécialité concernée par ce justificatif.");
        }
        String link = url == null || url.isBlank() ? null : url.trim();
        if (link != null && !(link.startsWith("https://") || link.startsWith("http://"))) throw bad("Le lien doit commencer par http:// ou https://");
        if (link != null && link.length() > 500) throw bad("Lien trop long.");
        boolean hasFile = file != null && !file.isEmpty();
        if (link != null && DOCUMENT_ONLY_KINDS.contains(k)) {
            throw bad("« " + kindName + " » se dépose en fichier : un lien ne peut pas être vérifié.");
        }
        if ("LINKEDIN".equals(k) && link != null && !isLinkedInUrl(link)) {
            throw bad("Le lien doit pointer vers un profil LinkedIn (linkedin.com/in/…).");
        }
        if (!hasFile && !LINK_PROOF_KINDS.contains(k)) {
            throw bad("Ajoutez le document (« " + kindName + " ») : formats PDF, JPG ou PNG, 5 Mo maximum.");
        }
        if (!hasFile && link == null) throw bad("Le profil LinkedIn et le portfolio se justifient par un lien.");
        if (evidence.countByCaseId(c.getId()) >= MAX_EVIDENCE) throw bad("Vingt justificatifs au maximum par dossier.");
        VerificationEvidence replaced = null;
        if (replacesId != null) {
            replaced = evidence.findByIdAndOwnerUserId(replacesId, user.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif à remplacer introuvable"));
            if (!c.getId().equals(replaced.getCaseId())) throw bad("Ce justificatif n'appartient pas à votre dossier.");
            if (REMPLACE.equals(replaced.getStatus())) throw bad("Cette version est déjà remplacée.");
            if (VALIDE.equals(replaced.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Ce justificatif a déjà été validé par l'équipe : il n'a pas à être remplacé.");
            }
        }
        if (replaced == null) {
            // Le serveur reconnaît seul la version en cours : redéposer la même pièce archive l'ancienne
            // au lieu d'aligner deux versions concurrentes. Une preuve validée reste intacte, elle ne se
            // remplace jamais en silence — l'administration doit la revoir.
            final String specialty = code;
            replaced = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream()
                    .filter(p -> k.equals(p.getKind()) && sc.equals(p.getScope())
                            && java.util.Objects.equals(specialty, p.getSpecialtyCode()))
                    .filter(p -> !REMPLACE.equals(p.getStatus()) && !VALIDE.equals(p.getStatus()))
                    .reduce((older, newer) -> newer).orElse(null);
            if (replaced != null) replacesId = replaced.getId();
        }

        VerificationEvidence e = new VerificationEvidence();
        e.setCaseId(c.getId());
        e.setOwnerUserId(user.getId());
        e.setKind(k);
        e.setPurpose(purpose == null || purpose.isBlank() ? null : purpose.trim().substring(0, Math.min(200, purpose.trim().length())));
        e.setScope(sc);
        e.setSpecialtyCode(code);
        e.setDeclaredLabel(l);
        e.setLinkUrl(link);
        e.setReplacesEvidenceId(replacesId);
        e.setStatus(FOURNI);
        if (hasFile) {
            try {
                // Un RIB reste dans un dossier séparé : il ne se manipule jamais comme un justificatif ordinaire.
                e.setStorageKey(storage.saveDocument(RIB_KIND.equals(k) ? "rib" : "verification", file.getBytes(),
                        Set.of(FileSignature.PDF, FileSignature.PNG, FileSignature.JPEG), MAX_BYTES, "Justificatif"));
            } catch (IllegalArgumentException ex) {
                throw bad(ex.getMessage() + ". Formats acceptés : PDF, JPG, PNG (5 Mo maximum).");
            } catch (java.io.IOException ex) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Enregistrement du justificatif impossible.");
            }
            String name = file.getOriginalFilename() == null ? "justificatif" : file.getOriginalFilename();
            e.setFileName(name.length() > 200 ? name.substring(0, 200) : name);
            e.setFileSize((int) Math.min(Integer.MAX_VALUE, file.getSize()));
            e.setMimeType(file.getContentType());
        }
        evidence.save(e);
        if (replaced != null) {
            String from = replaced.getStatus();
            replaced.setStatus(REMPLACE);
            evidence.save(replaced);
            // Une seule écriture d'historique suffit : la nouvelle version vit sa propre ligne,
            // elle reste donc supprimable tant que l'administration ne s'est pas prononcée dessus.
            record(c, replaced.getId(), null, user, "EVIDENCE_REPLACED", from, REMPLACE,
                    "Nouvelle version déposée : « " + l + " ».", null);
        }
        if (DRAFT.equals(c.getStatus()) || NOT_STARTED.equals(c.getStatus())) {
            c.setStatus(DRAFT);
            cases.save(c);
        }
        audit.ok("VERIFICATION_EVIDENCE_ADDED", user, "VERIFICATION", c.getId(),
                k + " · " + l + (replaced == null ? "" : " · remplace #" + replaced.getId()));
        return evidenceView(e);
    }

    static boolean isLinkedInUrl(String link) {
        String lowered = link.toLowerCase(Locale.ROOT);
        return lowered.startsWith("https://www.linkedin.com/") || lowered.startsWith("https://linkedin.com/")
                || lowered.startsWith("http://www.linkedin.com/") || lowered.startsWith("http://linkedin.com/");
    }

    private static String scopeLabel(String scope) {
        return switch (scope) {
            case "ORGANIZATION" -> "l'existence de l'organisation";
            case "REPRESENTATIVE" -> "l'autorisation de représenter l'organisation";
            case "SPECIALTY" -> "une spécialité";
            default -> "votre dossier";
        };
    }

    /** Pont de compatibilité : un justificatif déposé via l'ancien espace expert entre aussi dans le nouveau dossier. */
    @Transactional
    public void recordExpertProof(User owner, String kind, String label, String storageKey, String fileName,
                                  int fileSize, String url, Instant createdAt) {
        if (owner == null || owner.getRole() != Role.FORMATEUR) return;
        VerificationCase c = ensureCase(owner);
        VerificationEvidence e = new VerificationEvidence();
        e.setCaseId(c.getId());
        e.setOwnerUserId(owner.getId());
        e.setKind(kind == null ? "OTHER" : kind.trim().toUpperCase(Locale.ROOT));
        e.setPurpose("EXPERT_PROFILE");
        e.setScope("CASE");
        e.setDeclaredLabel(label == null ? "Justificatif" : label.trim());
        e.setStorageKey(storageKey);
        e.setFileName(fileName);
        e.setFileSize(Math.max(0, fileSize));
        e.setLinkUrl(url);
        e.setStatus(FOURNI);
        evidence.save(e);
        if (DRAFT.equals(c.getStatus()) || NOT_STARTED.equals(c.getStatus())) {
            c.setStatus(DRAFT);
            cases.save(c);
        }
    }

    /**
     * Pont de compatibilité : retire le justificatif miroir déposé via l'ancien espace expert.
     * Retourne faux si la vérification a validé cette preuve ou l'a citée dans son historique :
     * dans ce cas le fichier ne doit pas être supprimé par l'appelant.
     */
    @Transactional
    public boolean removeExpertProof(User owner, String storageKey, String url) {
        if (owner == null || owner.getRole() != Role.FORMATEUR) return true;
        VerificationCase c = ensureCase(owner);
        VerificationEvidence e = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream()
                .filter(x -> x.getStorageKey() != null && x.getStorageKey().equals(storageKey)
                        || x.getStorageKey() == null && x.getLinkUrl() != null && x.getLinkUrl().equals(url))
                .findFirst()
                .orElse(null);
        if (e == null) return true;
        if (VALIDE.equals(e.getStatus()) || decisions.existsByEvidenceId(e.getId())) {
            return false;
        }
        evidence.delete(e);
        return true;
    }

    @Transactional
    public void deleteEvidence(User user, Long evidenceId) {
        VerificationEvidence e = evidence.findByIdAndOwnerUserId(evidenceId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable"));
        if (VALIDE.equals(e.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce justificatif a déjà été validé : il ne peut plus être supprimé.");
        }
        if (REMPLACE.equals(e.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce justificatif est archivé comme version antérieure : il reste dans l'historique du dossier.");
        }
        if (decisions.existsByEvidenceId(e.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce justificatif figure dans l'historique de vérification : il ne peut plus être supprimé.");
        }
        evidence.delete(e);
        if (e.getStorageKey() != null) storage.delete(e.getStorageKey());
        audit.ok("VERIFICATION_EVIDENCE_REMOVED", user, "VERIFICATION", e.getCaseId(), e.getKind() + " · " + e.getDeclaredLabel());
    }

    @Transactional(readOnly = true)
    public FileOut evidenceFile(User viewer, Long evidenceId) {
        VerificationEvidence e = evidence.findById(evidenceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable"));
        boolean admin = viewer != null && viewer.getRole() == Role.ADMINISTRATEUR;
        boolean own = viewer != null && viewer.getId().equals(e.getOwnerUserId());
        if (!(admin || own) || e.getStorageKey() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable");
        }
        Resource r = storage.load(e.getStorageKey());
        if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier introuvable");
        if (admin) {
            // Un relevé bancaire est une donnée de paiement : sa consultation est tracée séparément.
            audit.ok(RIB_KIND.equals(e.getKind()) ? "VERIFICATION_RIB_VIEWED" : "VERIFICATION_EVIDENCE_VIEWED",
                    viewer, "VERIFICATION", e.getCaseId(),
                    RIB_KIND.equals(e.getKind()) ? "Relevé bancaire du dossier " + e.getCaseId() : "Preuve " + e.getId());
        }
        return new FileOut(r, storage.mediaType(e.getStorageKey()), e.getFileName());
    }

    /* ------------------------------------------------------------------ spécialités expert */

    @Transactional
    public Map<String, Object> requestSpecialty(User user, String specialtyCode, String note) {
        VerificationCase c = ensureCase(user);
        if (!EXPERT.equals(c.getCaseType())) throw bad("Les spécialités concernent les experts.");
        Trainer t = trainerOf(c);
        if (t == null) throw bad("Complétez d'abord votre profil expert.");
        String code = specialtyCode == null ? "" : specialtyCode.trim().toUpperCase(Locale.ROOT);
        if (!SPECIALTIES.containsKey(code)) throw bad("Spécialité inconnue.");
        VerificationSpecialty s = specialties.findByTrainerIdAndSpecialtyCode(t.getId(), code).orElseGet(VerificationSpecialty::new);
        if (s.getId() != null && APPROVED.equals(s.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette spécialité est déjà approuvée.");
        }
        s.setTrainerId(t.getId());
        s.setSpecialtyCode(code);
        s.setLabel(SPECIALTIES.get(code));
        s.setStatus(PENDING);
        s.setSubmittedAt(Instant.now());
        s.setNote(note == null || note.isBlank() ? null : note.trim().substring(0, Math.min(1000, note.trim().length())));
        specialties.save(s);
        if (DRAFT.equals(c.getStatus()) || NOT_STARTED.equals(c.getStatus())) {
            c.setStatus(DRAFT);
            cases.save(c);
        }
        audit.ok("VERIFICATION_SPECIALTY_REQUESTED", user, "VERIFICATION", c.getId(), code);
        return specialtyView(s);
    }

    @Transactional
    public void removeSpecialty(User user, Long id) {
        VerificationCase c = ensureCase(user);
        if (c.getTrainerId() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Spécialité introuvable");
        VerificationSpecialty s = specialties.findByIdAndTrainerId(id, c.getTrainerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Spécialité introuvable"));
        if (APPROVED.equals(s.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une spécialité approuvée ne peut pas être retirée par l'expert.");
        }
        specialties.delete(s);
        audit.ok("VERIFICATION_SPECIALTY_REMOVED", user, "VERIFICATION", c.getId(), s.getSpecialtyCode());
    }

    /* ------------------------------------------------------------------ administration */

    @Transactional(readOnly = true)
    public Map<String, Object> adminOverview() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pending", cases.countByStatus(PENDING));
        m.put("changesRequested", cases.countByStatus(CHANGES_REQUESTED));
        m.put("approved", cases.countByStatus(APPROVED));
        m.put("rejected", cases.countByStatus(REJECTED));
        m.put("suspended", cases.countByStatus(SUSPENDED));
        m.put("draft", cases.countByStatus(DRAFT) + cases.countByStatus(NOT_STARTED));
        return m;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminCases(String status, String type, String query) {
        String st = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        String tp = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return cases.findAllByOrderByUpdatedAtDesc().stream()
                .filter(c -> st.isBlank() || st.equals(c.getStatus()))
                .filter(c -> tp.isBlank() || tp.equals(c.getCaseType()))
                .map(c -> {
                    Map<String, Object> m = caseView(c, false);
                    User u = users.findById(c.getUserId()).orElse(null);
                    m.put("userName", u == null ? null : u.getFullName());
                    m.put("userEmail", u == null ? null : u.getEmail());
                    Organization o = organizationOf(c);
                    m.put("organizationName", o == null ? null : o.getName());
                    Trainer t = trainerOf(c);
                    m.put("expertName", t == null ? null : t.getFullName());
                    List<VerificationEvidence> proofs = evidence.findByCaseIdOrderByCreatedAtAsc(c.getId());
                    m.put("evidenceTotal", proofs.size());
                    m.put("evidenceValid", proofs.stream().filter(p -> VALIDE.equals(p.getStatus())).count());
                    m.put("evidencePending", proofs.stream()
                            .filter(p -> FOURNI.equals(p.getStatus()) || EN_COURS_DE_VERIFICATION.equals(p.getStatus()))
                            .count());
                    return m;
                })
                .filter(m -> q.isBlank()
                        || haystack(m.get("userName"), m.get("userEmail"), m.get("organizationName")).contains(q))
                .toList();
    }

    private static String haystack(Object... values) {
        StringBuilder b = new StringBuilder();
        for (Object value : values) {
            if (value != null) b.append(value).append(' ');
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminDetail(Long caseId) {
        VerificationCase c = cases.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dossier introuvable"));
        User u = users.findById(c.getUserId()).orElse(null);
        Map<String, Object> out = caseView(c, true);
        if (u == null) {
            out.put("user", null);
        } else {
            // Map.of refuse les valeurs null : un compte sans nom ou sans e-mail ferait échouer le détail admin.
            Map<String, Object> user = new LinkedHashMap<>();
            user.put("id", u.getId());
            user.put("fullName", u.getFullName());
            user.put("email", u.getEmail());
            user.put("role", u.getRole() == null ? null : u.getRole().name());
            user.put("active", u.isActive());
            user.put("demo", u.isDemo());
            user.put("emailVerified", u.isEmailVerified());
            user.put("createdAt", u.getCreatedAt() == null ? null : u.getCreatedAt().toString());
            out.put("user", user);
        }
        out.put("evidence", evidenceViews(evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())));
        out.put("history", decisions.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream().map(this::decisionView).toList());
        if (EXPERT.equals(c.getCaseType())) out.put("specialties", specialtyViews(c));
        if (RECRUITER.equals(c.getCaseType())) out.put("organization", organizationView(c));
        out.put("progress", progress(c));
        if (EXPERT.equals(c.getCaseType())) {
            out.put("kindCatalog", KINDS);
            out.put("kindScopes", ordered(KIND_SCOPES));
            out.put("specialtyProofKinds", ordered(SPECIALTY_PROOF_KINDS));
            out.put("linkProofKinds", LINK_PROOF_KINDS);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> decideCase(User admin, Long caseId, String decision, String reason, Map<String, Object> checks) {
        requireAdmin(admin);
        VerificationCase c = cases.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dossier introuvable"));
        String action = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        String why = reason == null ? "" : reason.trim();
        if (why.length() > 2000) why = why.substring(0, 2000);
        String from = c.getStatus();
        String to;
        switch (action) {
            case "APPROVE" -> {
                List<String> missing = missingForSubmission(c, admin);
                if (!missing.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Dossier incomplet : " + String.join(", ", missing) + ".");
                }
                List<String> blocks = approvalBlocks(c);
                if (!blocks.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Décision impossible : " + String.join(" ; ", blocks)
                                    + ". Validez chaque preuve obligatoire avant d'approuver le dossier.");
                }
                if (EXPERT.equals(c.getCaseType()) && c.getTrainerId() != null
                        && specialties.countByTrainerIdAndStatus(c.getTrainerId(), APPROVED) == 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Approuvez d'abord au moins une spécialité de l'expert.");
                }
                to = APPROVED;
            }
            case "REJECT" -> {
                requireReason(why, "Indiquez le motif du refus : l'utilisateur y aura accès.");
                to = REJECTED;
            }
            case "REQUEST_CHANGES" -> {
                requireReason(why, "Précisez la correction attendue.");
                to = CHANGES_REQUESTED;
            }
            case "SUSPEND" -> {
                requireReason(why, "Indiquez le motif de la suspension.");
                to = SUSPENDED;
            }
            case "REOPEN" -> to = PENDING;
            default -> throw bad("Décision inconnue (APPROVE, REJECT, REQUEST_CHANGES, SUSPEND, REOPEN).");
        }
        c.setStatus(to);
        c.setDecidedByUserId(admin.getId());
        c.setLastDecisionAt(Instant.now());
        c.setDecisionNote(why.isBlank() ? null : why);
        if (APPROVED.equals(to)) {
            c.setNextReviewAt(Instant.now().plus(java.time.Duration.ofDays(365)));
        }
        cases.save(c);
        String checked = checkedItems(checks);
        record(c, null, null, admin, action, from, to, c.getDecisionNote(), checked);
        syncLegacy(c, to, admin, checks);
        audit.ok("VERIFICATION_" + action, admin, "VERIFICATION", c.getId(), c.getCaseType() + " · " + from + " → " + to);
        notifyOwner(c, to, c.getDecisionNote());
        return adminDetail(c.getId());
    }

    @Transactional
    public Map<String, Object> decideEvidence(User admin, Long evidenceId, String decision, String reason) {
        requireAdmin(admin);
        VerificationEvidence e = evidence.findById(evidenceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable"));
        VerificationCase c = cases.findById(e.getCaseId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dossier introuvable"));
        String action = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        String why = reason == null ? "" : reason.trim();
        String from = e.getStatus();
        if (REMPLACE.equals(from)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce justificatif a été remplacé par une version plus récente : décidez sur la version en cours.");
        }
        String to;
        switch (action) {
            case "VALIDATE" -> to = VALIDE;
            case "REFUSE" -> {
                requireReason(why, "Indiquez le motif précis du refus de ce justificatif.");
                to = REFUSE;
            }
            case "REQUEST_INFO" -> to = EN_COURS_DE_VERIFICATION;
            default -> throw bad("Décision inconnue (VALIDATE, REFUSE, REQUEST_INFO).");
        }
        e.setStatus(to);
        e.setReviewedByUserId(admin.getId());
        e.setReviewedAt(Instant.now());
        e.setRefusalReason(REFUSE.equals(to) ? why : null);
        evidence.save(e);
        record(c, e.getId(), null, admin, "EVIDENCE_" + action, from, to, why.isBlank() ? null : why, null);
        audit.ok("VERIFICATION_EVIDENCE_" + action, admin, "VERIFICATION", c.getId(), "Preuve " + e.getId());
        notifications.push("prep", e.getOwnerUserId(), "Justificatif " + (VALIDE.equals(to) ? "validé" : REFUSE.equals(to) ? "refusé" : "à compléter"),
                VALIDE.equals(to) ? "Le justificatif « " + e.getDeclaredLabel() + " » a été validé."
                        : REFUSE.equals(to) ? "Le justificatif « " + e.getDeclaredLabel() + " » a été refusé. Motif : " + why
                        : "Un complément est demandé pour le justificatif « " + e.getDeclaredLabel() + " ».",
                VALIDE.equals(to) ? "INFO" : "WARN");
        return adminDetail(c.getId());
    }

    @Transactional
    public Map<String, Object> decideSpecialty(User admin, Long specialtyId, String decision, String reason) {
        requireAdmin(admin);
        VerificationSpecialty s = specialties.findById(specialtyId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Spécialité introuvable"));
        VerificationCase c = s.getTrainerId() == null ? null
                : cases.findByTrainerIdAndCaseType(s.getTrainerId(), EXPERT).orElse(null);
        String action = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        String why = reason == null ? "" : reason.trim();
        String to;
        switch (action) {
            case "APPROVE" -> {
                // Une spécialité ne s'approuve que sur une preuve validée qui l'étaye réellement :
                // l'identité, le RIB et la charte sont exigés du dossier mais ne disent rien d'une compétence.
                if (c != null && !hasValidatedSpecialtyProof(c, s.getSpecialtyCode())) {
                    Set<String> accepted = SPECIALTY_PROOF_KINDS.getOrDefault(s.getSpecialtyCode(), Set.of());
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Approuvez d'abord une preuve qui étaye « " + s.getLabel() + " » ("
                                    + accepted.stream().map(KINDS::get).collect(Collectors.joining(", "))
                                    + "), rattachée à cette spécialité ou à votre dossier.");
                }
                to = APPROVED;
            }
            case "REJECT" -> {
                requireReason(why, "Indiquez le motif du refus de cette spécialité.");
                to = REJECTED;
            }
            case "SUSPEND" -> {
                requireReason(why, "Indiquez le motif de la suspension de cette spécialité.");
                to = SUSPENDED;
            }
            default -> throw bad("Décision inconnue (APPROVE, REJECT, SUSPEND).");
        }
        String from = s.getStatus();
        s.setStatus(to);
        s.setDecidedAt(Instant.now());
        s.setDecidedByUserId(admin.getId());
        s.setNote(why.isBlank() ? null : why);
        specialties.save(s);
        if (c != null) {
            record(c, null, s.getId(), admin, "SPECIALTY_" + action, from, to, why.isBlank() ? null : why, s.getSpecialtyCode());
            syncTrainerVisibility(c);
        }
        audit.ok("VERIFICATION_SPECIALTY_" + action, admin, "TRAINER", s.getTrainerId(), s.getSpecialtyCode() + " " + from + " → " + to);
        if (c != null) notifyOwner(c, c.getStatus(), "Spécialité « " + s.getLabel() + " » : " + statusLabel(to)
                + (why.isBlank() ? "" : " — " + why));
        return c == null ? specialtyView(s) : adminDetail(c.getId());
    }

    /** Preuve validée qui étaye une spécialité : rattachée à la spécialité, ou au dossier pour un type compétent. */
    private boolean hasValidatedSpecialtyProof(VerificationCase c, String specialtyCode) {
        Set<String> accepted = SPECIALTY_PROOF_KINDS.getOrDefault(specialtyCode, Set.of());
        if (accepted.isEmpty()) return false;
        return evidence.findByCaseIdOrderByCreatedAtAsc(c.getId()).stream()
                .filter(e -> VALIDE.equals(e.getStatus()) && !expired(e))
                .filter(e -> accepted.contains(e.getKind()))
                .anyMatch(e -> specialtyCode.equals(e.getSpecialtyCode()) || "CASE".equals(e.getScope()));
    }

    /* ------------------------------------------------------------------ contrôles publics */

    /** Un recruteur ne publie que si son dossier est approuvé et rattaché à cette organisation. */
    @Transactional(readOnly = true)
    public boolean canPublishOffers(User user, Organization org) {
        if (user == null || org == null) return false;
        if (user.getRole() == Role.ADMINISTRATEUR) return true;
        return cases.findByUserIdAndCaseType(user.getId(), RECRUITER)
                .filter(c -> APPROVED.equals(c.getStatus()))
                .filter(c -> c.getOrganizationId() == null || c.getOrganizationId().equals(org.getId()))
                .isPresent();
    }

    /**
     * Données de démonstration uniquement : approuve le dossier d'un compte amorcé, sinon la règle de
     * publication le bloquerait dès la première installation. Ne remplace jamais une décision déjà prise.
     */
    @Transactional
    public VerificationCase seedApprovedRecruiterCase(User recruiter, Organization org) {
        VerificationCase c = ensureCase(recruiter);
        if (!NOT_STARTED.equals(c.getStatus()) && !DRAFT.equals(c.getStatus())) return c;
        if (org != null) c.setOrganizationId(org.getId());
        Instant now = Instant.now();
        c.setStatus(APPROVED);
        if (c.getSubmittedAt() == null) c.setSubmittedAt(now);
        c.setLastDecisionAt(now);
        c.setDecisionNote("Jeu de démonstration : dossier approuvé à l’amorçage pour que l’entreprise puisse publier.");
        cases.save(c);
        if (org != null) {
            org.setVerified(true);
            org.setVerificationStatus("ADMIN_APPROVED");
            org.setVerificationMethod("ADMIN");
            organizations.save(org);
        }
        recruiter.setCompanyVerified(true);
        recruiter.setVerificationStatus("ADMIN_APPROVED");
        users.save(recruiter);
        return c;
    }

    /** Un expert n'est visible que si son dossier et au moins une spécialité sont approuvés. */
    @Transactional(readOnly = true)
    public boolean isExpertPubliclyVisible(Trainer trainer) {
        if (trainer == null || trainer.getId() == null || trainer.getUser() == null) return false;
        return cases.findByUserIdAndCaseType(trainer.getUser().getId(), EXPERT)
                .filter(c -> APPROVED.equals(c.getStatus()))
                .filter(c -> c.getTrainerId() == null || c.getTrainerId().equals(trainer.getId()))
                .isPresent()
                && specialties.countByTrainerIdAndStatus(trainer.getId(), APPROVED) > 0;
    }

    /** Spécialités réellement approuvées d'un expert : seule base de sa visibilité et de ses réservations. */
    @Transactional(readOnly = true)
    public Set<String> approvedSpecialtyCodes(Long trainerId) {
        if (trainerId == null) return Set.of();
        return specialties.findByTrainerIdAndStatus(trainerId, APPROVED).stream()
                .map(VerificationSpecialty::getSpecialtyCode)
                .collect(Collectors.toSet());
    }

    /** État réel du dossier expert, sans le créer : PENDING, APPROVED, REJECTED, CHANGES_REQUESTED, SUSPENDED ou null. */
    @Transactional(readOnly = true)
    public String expertCaseStatus(User user) {
        if (user == null || user.getId() == null) return null;
        return cases.findByUserIdAndCaseType(user.getId(), EXPERT)
                .map(VerificationCase::getStatus).orElse(null);
    }

    /* ------------------------------------------------------------------ synchronisation des anciens indicateurs */

    private void syncLegacy(VerificationCase c, String status, User admin, Map<String, Object> checks) {
        if (RECRUITER.equals(c.getCaseType())) {
            Organization org = organizationOf(c);
            User owner = users.findById(c.getUserId()).orElse(null);
            if (org != null) {
                org.setVerified(APPROVED.equals(status));
                org.setVerificationStatus(switch (status) {
                    case APPROVED -> "ADMIN_APPROVED";
                    case REJECTED -> "REJECTED";
                    case SUSPENDED -> "SUSPENDED";
                    case PENDING -> "PENDING";
                    case CHANGES_REQUESTED -> "CHANGES_REQUESTED";
                    default -> "PENDING";
                });
                if (APPROVED.equals(status)) org.setVerificationMethod("ADMIN");
                organizations.save(org);
            }
            if (owner != null) {
                owner.setCompanyVerified(APPROVED.equals(status));
                if (org != null) owner.setCompany(org.getName());
                users.save(owner);
            }
            return;
        }
        Trainer t = trainerOf(c);
        if (t == null) return;
        if (checks != null) {
            t.setVerifyIdentity(flag(checks, "identity"));
            t.setVerifyQualification(flag(checks, "qualification"));
            t.setVerifyExperience(flag(checks, "experience"));
            if (APPROVED.equals(status)) t.setVerifyChecklistAt(Instant.now());
        }
        switch (status) {
            case APPROVED -> {
                t.setVerificationStatus("APPROVED");
                t.setVerifiedAt(Instant.now());
                t.setVerifiedByUserId(admin == null ? null : admin.getId());
                t.setActive(true);
                t.setStatus("ACTIVE");
            }
            case REJECTED -> {
                t.setVerificationStatus("REJECTED");
                t.setPublished(false);
            }
            case SUSPENDED -> {
                t.setVerificationStatus("SUSPENDED");
                t.setPublished(false);
                t.setActive(false);
                t.setStatus("INACTIVE");
            }
            case PENDING, CHANGES_REQUESTED -> t.setPublished(false);
            default -> { }
        }
        t.setVerificationNote(c.getDecisionNote());
        trainers.save(t);
        syncTrainerVisibility(c);
    }

    /** Publie l'expert uniquement si le dossier et au moins une spécialité sont approuvés. */
    private void syncTrainerVisibility(VerificationCase c) {
        Trainer t = trainerOf(c);
        if (t == null) return;
        boolean approved = APPROVED.equals(c.getStatus());
        boolean anySpecialty = specialties.countByTrainerIdAndStatus(t.getId(), APPROVED) > 0;
        t.setVerificationStatus(approved ? "APPROVED" : switch (c.getStatus()) {
            case REJECTED -> "REJECTED";
            case SUSPENDED -> "SUSPENDED";
            default -> t.getVerificationStatus();
        });
        t.setPublished(approved && anySpecialty);
        if (SUSPENDED.equals(c.getStatus()) || REJECTED.equals(c.getStatus())) {
            t.setActive(false);
        }
        trainers.save(t);
    }

    /* ------------------------------------------------------------------ vues et utilitaires */

    private Map<String, Object> caseView(VerificationCase c, boolean withNote) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("type", c.getCaseType());
        m.put("typeLabel", EXPERT.equals(c.getCaseType()) ? "Expert" : "Recruteur");
        m.put("status", c.getStatus());
        m.put("statusLabel", statusLabel(c.getStatus()));
        m.put("submittedAt", c.getSubmittedAt() == null ? null : c.getSubmittedAt().toString());
        m.put("lastDecisionAt", c.getLastDecisionAt() == null ? null : c.getLastDecisionAt().toString());
        m.put("nextReviewAt", c.getNextReviewAt() == null ? null : c.getNextReviewAt().toString());
        m.put("updatedAt", c.getUpdatedAt() == null ? null : c.getUpdatedAt().toString());
        if (withNote) m.put("decisionNote", c.getDecisionNote());
        return m;
    }

    /** Liste des preuves avec le lien entre versions : chaque ligne dit si une version plus récente la reprise. */
    private List<Map<String, Object>> evidenceViews(List<VerificationEvidence> rows) {
        Map<Long, Long> replacesBy = new LinkedHashMap<>();
        for (VerificationEvidence row : rows) {
            if (row.getReplacesEvidenceId() != null) replacesBy.put(row.getReplacesEvidenceId(), row.getId());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (VerificationEvidence row : rows) {
            Map<String, Object> m = evidenceView(row);
            m.put("replacedBy", replacesBy.get(row.getId()));
            out.add(m);
        }
        return out;
    }

    private Map<String, Object> evidenceView(VerificationEvidence e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("kind", e.getKind());
        m.put("kindLabel", KINDS.getOrDefault(e.getKind(), e.getKind()));
        m.put("label", e.getDeclaredLabel());
        m.put("purpose", e.getPurpose());
        m.put("scope", e.getScope());
        m.put("specialtyCode", e.getSpecialtyCode());
        m.put("status", e.getStatus());
        m.put("statusLabel", statusLabel(e.getStatus()));
        m.put("fileName", e.getFileName());
        m.put("fileSize", e.getFileSize());
        m.put("hasFile", e.getStorageKey() != null);
        m.put("link", e.getLinkUrl());
        m.put("replaces", e.getReplacesEvidenceId());
        m.put("replacedBy", null);
        m.put("bankDetail", RIB_KIND.equals(e.getKind()));
        m.put("refusalReason", e.getRefusalReason());
        m.put("reviewedAt", e.getReviewedAt() == null ? null : e.getReviewedAt().toString());
        m.put("expiresAt", e.getExpiresAt() == null ? null : e.getExpiresAt().toString());
        m.put("createdAt", e.getCreatedAt() == null ? null : e.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> decisionView(VerificationDecision d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("action", d.getAction());
        m.put("fromStatus", d.getFromStatus());
        m.put("toStatus", d.getToStatus());
        m.put("reason", d.getReason());
        m.put("checkedItems", d.getCheckedItems());
        m.put("evidenceId", d.getEvidenceId());
        m.put("evidenceLabel", d.getEvidenceId() == null ? null
                : evidence.findById(d.getEvidenceId()).map(VerificationEvidence::getDeclaredLabel).orElse(null));
        m.put("specialtyId", d.getSpecialtyId());
        m.put("specialtyCode", d.getSpecialtyId() == null ? null
                : specialties.findById(d.getSpecialtyId()).map(VerificationSpecialty::getSpecialtyCode).orElse(null));
        m.put("actorUserId", d.getActorUserId());
        m.put("at", d.getCreatedAt() == null ? null : d.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> specialtyView(VerificationSpecialty s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("code", s.getSpecialtyCode());
        m.put("label", s.getLabel());
        m.put("status", s.getStatus());
        m.put("statusLabel", statusLabel(s.getStatus()));
        m.put("note", s.getNote());
        m.put("submittedAt", s.getSubmittedAt() == null ? null : s.getSubmittedAt().toString());
        m.put("decidedAt", s.getDecidedAt() == null ? null : s.getDecidedAt().toString());
        return m;
    }

    private List<Map<String, Object>> specialtyViews(VerificationCase c) {
        if (c.getTrainerId() == null) return List.of();
        return specialties.findByTrainerIdOrderBySpecialtyCodeAsc(c.getTrainerId()).stream().map(this::specialtyView).toList();
    }

    private Map<String, Object> organizationView(VerificationCase c) {
        Organization o = organizationOf(c);
        if (o == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("name", o.getName());
        m.put("ice", o.getIce());
        m.put("website", o.getWebsite());
        m.put("sector", o.getSector());
        m.put("city", o.getCity());
        m.put("verified", o.isVerified());
        m.put("verificationStatus", o.getVerificationStatus());
        m.put("verificationMethod", o.getVerificationMethod());
        return m;
    }

    private Organization organizationOf(VerificationCase c) {
        if (c.getOrganizationId() != null) {
            return organizations.findById(c.getOrganizationId()).orElse(null);
        }
        User u = users.findById(c.getUserId()).orElse(null);
        if (u == null) return null;
        return memberships.findByUserIdAndActiveTrue(u.getId()).stream().findFirst()
                .map(Membership::getOrganization)
                .map(o -> {
                    c.setOrganizationId(o.getId());
                    return o;
                })
                .orElse(null);
    }

    private Trainer trainerOf(VerificationCase c) {
        if (c.getTrainerId() != null) return trainers.findById(c.getTrainerId()).orElse(null);
        return trainers.findByUser_Id(c.getUserId()).map(t -> {
            c.setTrainerId(t.getId());
            return t;
        }).orElse(null);
    }

    private void record(VerificationCase c, Long evidenceId, Long specialtyId, User actor, String action,
                        String from, String to, String reason, String checked) {
        VerificationDecision d = new VerificationDecision();
        d.setCaseId(c.getId());
        d.setEvidenceId(evidenceId);
        d.setSpecialtyId(specialtyId);
        d.setActorUserId(actor == null ? null : actor.getId());
        d.setAction(action);
        d.setFromStatus(from);
        d.setToStatus(to);
        d.setReason(reason);
        d.setCheckedItems(checked);
        decisions.save(d);
    }

    private void notifyAdmins(VerificationCase c, String title, String body) {
        users.findByRole(Role.ADMINISTRATEUR).forEach(a ->
                notifications.push("prep", a.getId(), title, body, "INFO"));
    }

    private void notifyOwner(VerificationCase c, String status, String note) {
        String title;
        String body;
        String kind;
        if (APPROVED.equals(status)) {
            title = EXPERT.equals(c.getCaseType()) ? "Profil expert vérifié" : "Organisation vérifiée";
            body = EXPERT.equals(c.getCaseType())
                    ? "Votre dossier professionnel est approuvé. Seules vos spécialités approuvées et vos packs actifs sont proposés aux candidats."
                    : "Votre organisation et votre qualité de représentant sont approuvées. Vous pouvez publier des offres.";
            kind = "INFO";
        } else if (REJECTED.equals(status)) {
            title = "Dossier de vérification refusé";
            body = "Votre dossier n'a pas été retenu." + (note == null ? "" : " Motif : " + note);
            kind = "WARN";
        } else if (SUSPENDED.equals(status)) {
            title = "Vérification suspendue";
            body = "Votre vérification professionnelle est suspendue et votre visibilité publique retirée."
                    + (note == null ? "" : " Motif : " + note);
            kind = "WARN";
        } else if (CHANGES_REQUESTED.equals(status)) {
            title = "Correction demandée";
            body = "L'équipe HireLink demande une correction sur votre dossier." + (note == null ? "" : " " + note);
            kind = "WARN";
        } else {
            title = "Dossier en cours d'examen";
            body = "Votre dossier de vérification a été soumis. Vous serez notifié de la décision.";
            kind = "INFO";
        }
        notifications.push(EXPERT.equals(c.getCaseType()) ? "prep" : "team", c.getUserId(), title, body, kind);
    }

    private static String checkedItems(Map<String, Object> checks) {
        if (checks == null || checks.isEmpty()) return null;
        List<String> keys = new ArrayList<>();
        if (flag(checks, "organization")) keys.add("organisation");
        if (flag(checks, "representative")) keys.add("représentant");
        if (flag(checks, "identity")) keys.add("identité");
        if (flag(checks, "qualification")) keys.add("qualification");
        if (flag(checks, "experience")) keys.add("expérience");
        if (flag(checks, "documents")) keys.add("documents");
        return keys.isEmpty() ? null : String.join(", ", keys);
    }

    private static boolean flag(Map<String, Object> checks, String key) {
        Object v = checks == null ? null : checks.get(key);
        return v instanceof Boolean b ? b : v != null && "true".equalsIgnoreCase(String.valueOf(v).trim());
    }

    private static void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration");
        }
    }

    private static void requireReason(String reason, String message) {
        if (reason == null || reason.length() < 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static String statusLabel(String status) {
        if (status == null) return "";
        return switch (status) {
            case NOT_STARTED -> "Non commencé";
            case DRAFT -> "Brouillon";
            case PENDING -> "En attente";
            case CHANGES_REQUESTED -> "Corrections demandées";
            case APPROVED -> "Approuvé";
            case REJECTED -> "Refusé";
            case SUSPENDED -> "Suspendu";
            case FOURNI -> "Fourni";
            case EN_COURS_DE_VERIFICATION -> "En cours de vérification";
            case VALIDE -> "Validé";
            case REFUSE -> "Refusé";
            case EXPIRE -> "Expiré";
            case REMPLACE -> "Remplacé";
            default -> status;
        };
    }

    public record FileOut(Resource resource, String mediaType, String fileName) {}
}
