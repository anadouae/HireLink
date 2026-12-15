package ma.ensat.hirelink.service;

import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.OrgRole;
import ma.ensat.hirelink.model.OrganizationDepartment;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Tag;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.TagRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Offres + gate anti-fraude LinkedIn-like :
 * inscription libre ≠ publication libre (companyVerified).
 * Scan anti-fraude des offres. La suspension reste une action administrateur.
 */
@Service
public class JobOfferService {

    /** Score à partir duquel une offre « correspond au profil » du candidat. */
    public static final double PROFILE_MATCH_THRESHOLD = 50.0;

    private final JobOfferRepository jobOfferRepository;
    private final SkillMatchingService matchingService;
    private final ApplicationRepository applicationRepository;
    private final CompanyVerificationService companyVerificationService;
    private final FraudOfferScanService fraudOfferScanService;
    private final NotificationService notificationService;
    private final OrganizationService organizationService;
    private final TagRepository tagRepository;
    private final SkillCatalogService skillCatalog;
    private final OfferTermsService offerTerms;
    private final TextMatcher textMatcher;
    private final ResponsivenessService responsiveness;
    private final PlaceCatalogService placeCatalog;
    private final CompanyFollowService companyFollowService;
    private final AuditService audit;
    private final CatalogListingIndexer catalogIndexer;
    private final PlanPolicyService planPolicy;
    private final OrganizationDepartmentService departments;
    private final OfferPipelineService pipelineStages;
    private final OfferApplicationQuestionService applicationQuestions;
    private final VerificationService verificationService;

    public JobOfferService(
            JobOfferRepository jobOfferRepository,
            SkillMatchingService matchingService,
            ApplicationRepository applicationRepository,
            CompanyVerificationService companyVerificationService,
            FraudOfferScanService fraudOfferScanService,
            NotificationService notificationService,
            OrganizationService organizationService,
            TagRepository tagRepository,
            SkillCatalogService skillCatalog,
            OfferTermsService offerTerms,
            TextMatcher textMatcher,
            PlaceCatalogService placeCatalog,
            ResponsivenessService responsiveness,
            CompanyFollowService companyFollowService,
            AuditService audit,
            CatalogListingIndexer catalogIndexer,
            PlanPolicyService planPolicy,
            OrganizationDepartmentService departments,
            OfferPipelineService pipelineStages,
            OfferApplicationQuestionService applicationQuestions,
            VerificationService verificationService
    ) {
        this.planPolicy = planPolicy;
        this.tagRepository = tagRepository;
        this.skillCatalog = skillCatalog;
        this.offerTerms = offerTerms;
        this.textMatcher = textMatcher;
        this.placeCatalog = placeCatalog;
        this.responsiveness = responsiveness;
        this.companyFollowService = companyFollowService;
        this.organizationService = organizationService;
        this.jobOfferRepository = jobOfferRepository;
        this.matchingService = matchingService;
        this.applicationRepository = applicationRepository;
        this.companyVerificationService = companyVerificationService;
        this.fraudOfferScanService = fraudOfferScanService;
        this.notificationService = notificationService;
        this.audit = audit;
        this.catalogIndexer = catalogIndexer;
        this.departments = departments;
        this.pipelineStages = pipelineStages;
        this.applicationQuestions = applicationQuestions;
        this.verificationService = verificationService;
    }

    @Transactional(readOnly = true)
    public List<ApiDtos.JobOfferResponse> listPublic(User viewer) {
        Stream<ApiDtos.JobOfferResponse> stream = jobOfferRepository
                .findByPublishedTrueAndSuspendedFalse()
                .stream()
                .filter(o -> !isExpired(o) && !isHiddenFromCandidates(o))
                .map(o -> toDto(o, viewer, false, List.of()));
        if (viewer != null && viewer.getRole() == Role.CANDIDAT && matchingService.hasProfileData(viewer)
                && ma.ensat.hirelink.config.PlanSettings.candidateSeesMatch(viewer)) {
            return stream
                    .sorted(Comparator.comparingDouble((ApiDtos.JobOfferResponse o) ->
                            o.matchScore() != null ? o.matchScore() : 0.0).reversed())
                    .toList();
        }
        return stream.toList();
    }

    /**
     * Vitrine paginée côté serveur : mêmes offres que {@link #listPublic} (publiées, non suspendues, ni clôturées,
     * ni archivées, date limite non dépassée), plus récentes d'abord, ordre stable, total exact. Une requête pour
     * la page (offre + recruteur + organisation) et une pour le total.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> listPublicPage(User viewer, int page, int size) {
        int safeSize = Math.max(1, Math.min(50, size));
        int safePage = Math.max(0, page);
        org.springframework.data.domain.Page<JobOffer> p = jobOfferRepository.findOpenToCandidates(
                BusinessTime.today(), org.springframework.data.domain.PageRequest.of(safePage, safeSize));
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("page", safePage);
        body.put("size", safeSize);
        body.put("totalElements", p.getTotalElements());
        body.put("totalPages", p.getTotalPages());
        body.put("items", p.getContent().stream().map(o -> toDto(o, viewer, false, List.of())).toList());
        return body;
    }

    @Transactional(readOnly = true)
    public List<ApiDtos.JobOfferResponse> listMine(User recruiter) {
        return listMine(recruiter, null);
    }

    @Transactional(readOnly = true)
    public List<ApiDtos.JobOfferResponse> listMine(User recruiter, Long departmentId) {
        // Offres de toute l'organisation (R02) : un collègue voit et pilote les mêmes offres que le pipeline.
        // L'appartenance gravée sur l'offre fait foi ; les auteurs membres restent inclus pour les offres
        // antérieures à cette colonne.
        if (recruiter.getRole() == Role.ADMINISTRATEUR) {
            return sorted(jobOfferRepository.findByRecruiterId(recruiter.getId()));
        }
        List<Long> authors = organizationService.orgMemberIds(recruiter);
        Organization org = organizationService.currentOrganization(recruiter);
        java.util.Map<Long, JobOffer> byId = new java.util.LinkedHashMap<>();
        if (org != null) {
            for (JobOffer o : jobOfferRepository.findByOrganizationId(org.getId())) byId.put(o.getId(), o);
        }
        for (JobOffer o : jobOfferRepository.findByRecruiterIdIn(authors)) byId.put(o.getId(), o);
        List<JobOffer> offers = new ArrayList<>(byId.values());
        Membership me = organizationService.activeMemberships(recruiter).stream().findFirst().orElse(null);
        // Tous les recruteurs voient toutes les offres de l'entreprise.
        // Le filtre par département (query param) sert au créateur et aux membres sans département.
        boolean mayFilter = me == null
                || me.getOrgRole() == OrgRole.OWNER
                || me.getDepartment() == null;
        if (mayFilter && departmentId != null) {
            if (departmentId <= 0L) {
                offers = offers.stream().filter(o -> o.getDepartment() == null).toList();
            } else {
                offers = offers.stream()
                        .filter(o -> o.getDepartment() != null && departmentId.equals(o.getDepartment().getId()))
                        .toList();
            }
        }
        return sorted(offers);
    }

    private List<ApiDtos.JobOfferResponse> sorted(List<JobOffer> offers) {
        java.util.Map<Long, java.util.List<ApiDtos.ApplicationQuestionView>> qmap =
                applicationQuestions.listViewsByOfferIds(offers.stream().map(JobOffer::getId).toList());
        return offers.stream()
                .sorted(Comparator.comparing(JobOffer::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(o -> toDto(o, null, true, qmap.getOrDefault(o.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ApiDtos.JobOfferResponse get(Long id, User viewer) {
        JobOffer o = jobOfferRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        boolean owner = viewer != null && organizationService.canManageOffer(viewer, o);
        boolean admin = viewer != null && viewer.getRole() == Role.ADMINISTRATEUR;
        if (!isOpenToCandidates(o) && !owner && !admin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Offre non publique");
        }
        return toDto(o, viewer, owner);
    }

    /** Compteur de vues : une fiche ouverte par un candidat (ou un visiteur), jamais par l'entreprise elle-même. */
    @Transactional
    public long recordView(Long id, User viewer) {
        JobOffer o = jobOfferRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        if (!isOpenToCandidates(o)) return o.getViewCount();
        if (viewer != null && viewer.getRole() != Role.CANDIDAT) return o.getViewCount();
        jobOfferRepository.incrementViewCount(id);
        return o.getViewCount() + 1;
    }

    @Transactional
    public ApiDtos.JobOfferResponse create(User recruiter, ApiDtos.JobOfferRequest req) {
        requireRecruiter(recruiter);
        boolean wantPublish = req.published();
        if (wantPublish) {
            assertCanPublish(recruiter);
        }
        List<OfferPipelineService.StageDraft> pipelineDraft = req.pipelineStages() == null ? null
                : req.pipelineStages().stream()
                    .map(d -> d == null ? null : new OfferPipelineService.StageDraft(d.label(), d.candidateLabel(), d.systemCode()))
                    .toList();
        // Pipeline vérifié avant d'enregistrer quoi que ce soit (nom vide ou en double = 400/409, rien n'est créé).
        pipelineStages.validateDraft(pipelineDraft);
        JobOffer o = new JobOffer();
        o.setRecruiter(recruiter);
        // Le propriétaire de l'offre est gravé à la création (A1) : il ne suit plus les mouvements de
        // l'auteur entre deux organisations. Un administrateur sans espace entreprise n'en attache aucun.
        o.setOrganization(organizationService.currentOrganization(recruiter));
        applyWithFraudGate(o, req, wantPublish);
        applyDepartment(o, req.departmentId(), recruiter);
        jobOfferRepository.save(o);
        pipelineStages.createFromDraft(o, pipelineDraft);
        applicationQuestions.saveForOffer(o, req.applicationQuestions(), false);
        syncCatalog(o);
        audit.ok(wantPublish ? "OFFER_PUBLISHED" : "OFFER_CREATED", recruiter, "OFFER", o.getId(), o.getTitle());
        if (o.isPublished()) { companyFollowService.announceNewOffer(o); announceToSubscribers(o); }
        return toDto(o, null);
    }

    @Transactional
    public ApiDtos.JobOfferResponse update(User recruiter, Long id, ApiDtos.JobOfferRequest req) {
        JobOffer o = jobOfferRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        organizationService.assertCanTreatOffer(recruiter, o);
        boolean wasPublished = o.isPublished();
        boolean wantPublish = req.published();
        if (wantPublish && recruiter.getRole() != Role.ADMINISTRATEUR) {
            assertCanPublish(recruiter, o.isPublished() ? o.getId() : null);
        }
        if (o.isSuspended() && wantPublish && recruiter.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Cette offre est suspendue. Pour en savoir plus, consultez l'Aide ou contactez le support : support@hirelink.ma");
        }
        applyWithFraudGate(o, req, wantPublish);
        applyDepartment(o, req.departmentId(), recruiter);
        jobOfferRepository.save(o);
        pipelineStages.ensureDefaults(o);
        applicationQuestions.saveForOffer(o, req.applicationQuestions(), wasPublished);
        syncCatalog(o);
        audit.ok("OFFER_UPDATED", recruiter, "OFFER", o.getId(), o.getTitle());
        if (o.isPublished() && !wasPublished) { companyFollowService.announceNewOffer(o); announceToSubscribers(o); }
        return toDto(o, null);
    }

    private void applyDepartment(JobOffer o, Long departmentId, User actor) {
        Membership me = actor == null ? null
                : organizationService.activeMemberships(actor).stream().findFirst().orElse(null);
        if (me != null && me.getOrgRole() != OrgRole.OWNER && me.getDepartment() != null) {
            OrganizationDepartment forced = me.getDepartment();
            if (departmentId != null && departmentId > 0L && !departmentId.equals(forced.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Vous ne pouvez rattacher une offre qu'à votre département « " + forced.getName() + " ».");
            }
            o.setDepartment(forced);
            return;
        }
        if (departmentId == null) {
            // Absent du payload JSON (souvent) : ne pas effacer. Pour effacer, envoyer 0.
            return;
        }
        if (departmentId <= 0L) {
            o.setDepartment(null);
            return;
        }
        OrganizationDepartment d = departments.requireForOrg(departmentId, o.getOrganization());
        o.setDepartment(d);
    }

    @Transactional
    public void delete(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        // Cohérence recruteur ↔ candidat : on ne supprime jamais l'historique d'un candidat.
        if (!applicationRepository.findByJobOfferId(id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cette offre a déjà des candidatures : archivez-la pour la retirer de votre espace sans effacer l'historique des candidats.");
        }
        String titre = o.getTitle();
        catalogIndexer.removeByOriginRef(ma.ensat.hirelink.model.CatalogListing.ORIGIN_INTERNAL, id);
        jobOfferRepository.delete(o);
        audit.ok("OFFER_DELETED", recruiter, "OFFER", id, titre);
    }

    /** Publier ne veut pas dire « enregistrer de nouveau » : on ne rejoue pas tout le formulaire pour un interrupteur. */
    @Transactional
    public ApiDtos.JobOfferResponse publish(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        if (o.getArchivedAt() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette offre est archivée : commencez par la restaurer.");
        }
        if (o.getClosedAt() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette offre est clôturée : rouvrez les candidatures avant de la publier.");
        }
        if (o.isSuspended() && recruiter.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Cette offre est suspendue. Pour en savoir plus, consultez l'Aide ou contactez le support : support@hirelink.ma");
        }
        if (o.isPublished()) return toDto(o, null);
        if (recruiter.getRole() != Role.ADMINISTRATEUR) assertCanPublish(recruiter, o.getId());
        var scan = fraudOfferScanService.scan(o.getTitle(), o.getDescription());
        if (scan.blockPublish()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, scan.message());
        }
        if (scan.softFlag()) {
            o.setQuarantineReason(scan.reasonCode() + ": " + String.join(", ", scan.hits()));
            jobOfferRepository.save(o);
            syncCatalog(o);
            return toDto(o, null);
        }
        o.setPublished(true);
        o.setQuarantineReason(null);
        jobOfferRepository.save(o);
        syncCatalog(o);
        audit.ok("OFFER_PUBLISHED", recruiter, "OFFER", o.getId(), o.getTitle());
        companyFollowService.announceNewOffer(o); announceToSubscribers(o);
        return toDto(o, null);
    }

    @Transactional
    public ApiDtos.JobOfferResponse unpublish(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        boolean etaitPubliee = o.isPublished();
        o.setPublished(false);
        jobOfferRepository.save(o);
        syncCatalog(o);
        if (etaitPubliee) {
            audit.ok("OFFER_UNPUBLISHED", recruiter, "OFFER", o.getId(), o.getTitle());
        }
        return toDto(o, null);
    }

    /**
     * Clôturer arrête la collecte de candidatures sans rien effacer : l'offre garde ses dossiers,
     * le recruteur garde la preuve du recrutement réalisé.
     */
    @Transactional
    public ApiDtos.JobOfferResponse close(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        boolean etaitOuverte = o.getClosedAt() == null;
        if (etaitOuverte) o.setClosedAt(Instant.now());
        jobOfferRepository.save(o);
        syncCatalog(o);
        if (etaitOuverte) {
            audit.ok("OFFER_CLOSED", recruiter, "OFFER", o.getId(), o.getTitle());
        }
        return toDto(o, null);
    }

    @Transactional
    public ApiDtos.JobOfferResponse reopen(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        if (o.getArchivedAt() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette offre est archivée : commencez par la restaurer.");
        }
        o.setClosedAt(null);
        jobOfferRepository.save(o);
        syncCatalog(o);
        audit.ok("OFFER_REOPENED", recruiter, "OFFER", o.getId(), o.getTitle());
        return toDto(o, null);
    }

    @Transactional
    public ApiDtos.JobOfferResponse archive(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        boolean etaitActive = o.getArchivedAt() == null;
        if (etaitActive) o.setArchivedAt(Instant.now());
        jobOfferRepository.save(o);
        syncCatalog(o);
        if (etaitActive) {
            audit.ok("OFFER_ARCHIVED", recruiter, "OFFER", o.getId(), o.getTitle());
        }
        return toDto(o, null);
    }

    @Transactional
    public ApiDtos.JobOfferResponse unarchive(User recruiter, Long id) {
        JobOffer o = requireManaged(recruiter, id);
        o.setArchivedAt(null);
        jobOfferRepository.save(o);
        syncCatalog(o);
        audit.ok("OFFER_UNARCHIVED", recruiter, "OFFER", o.getId(), o.getTitle());
        return toDto(o, null);
    }

    /** Relancer une recherche : on repart du texte et des conditions, jamais du compteur de candidatures. */
    @Transactional
    public ApiDtos.JobOfferResponse duplicate(User recruiter, Long id) {
        JobOffer src = requireManaged(recruiter, id);
        JobOffer copy = new JobOffer();
        copy.setRecruiter(recruiter);
        copy.setOrganization(src.getOrganization());
        copy.setTitle(src.getTitle());
        copy.setDescription(src.getDescription());
        copy.setRequiredSkills(src.getRequiredSkills());
        copy.setNiceToHaveSkills(src.getNiceToHaveSkills());
        copy.setTags(new LinkedHashSet<>(src.getTags()));
        copy.setLocation(src.getLocation());
        copy.setContractType(src.getContractType());
        copy.setCompensationType(src.getCompensationType());
        copy.setSalaryMin(src.getSalaryMin());
        copy.setSalaryMax(src.getSalaryMax());
        copy.setSalaryPeriod(src.getSalaryPeriod());
        copy.setSalaryBasis(src.getSalaryBasis());
        copy.setCurrency(src.getCurrency());
        copy.setDurationMonths(src.getDurationMonths());
        copy.setStartDate(src.getStartDate());
        copy.setStartAsap(src.getStartAsap());
        copy.setAgreementRequired(src.getAgreementRequired());
        copy.setHiringPossible(src.getHiringPossible());
        copy.setProbationMonths(src.getProbationMonths());
        copy.setSchedule(src.getSchedule());
        copy.setWorkMode(src.getWorkMode());
        copy.setExperienceLevel(src.getExperienceLevel());
        copy.setEducationLevel(src.getEducationLevel());
        copy.setPositions(src.getPositions());
        copy.setBenefits(src.getBenefits());
        Long srcDeptId = src.getDepartment() != null ? src.getDepartment().getId() : 0L;
        applyDepartment(copy, srcDeptId, recruiter);
        // une copie ne renaît pas avec une date limite déjà dépassée
        copy.setDeadline(src.getDeadline() != null && src.getDeadline().isAfter(BusinessTime.today()) ? src.getDeadline() : null);
        copy.setAskSalaryExpectation(src.isAskSalaryExpectation());
        copy.setPublished(false);
        jobOfferRepository.save(copy);
        pipelineStages.ensureDefaults(copy);
        applicationQuestions.copyTo(src, copy);
        audit.ok("OFFER_DUPLICATED", recruiter, "OFFER", copy.getId(), "copie de l'offre " + id + " — " + copy.getTitle());
        return toDto(copy, null);
    }

    /** Prolonger depuis la date en cours : sinon « +7 jours » sur une offre expirée repartirait de hier. */
    @Transactional
    public ApiDtos.JobOfferResponse extendDeadline(User recruiter, Long id, Integer days) {
        JobOffer o = requireManaged(recruiter, id);
        int add = days == null ? 0 : days;
        if (add < 1 || add > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indiquez une prolongation entre 1 et 180 jours.");
        }
        LocalDate base = o.getDeadline() != null && o.getDeadline().isAfter(BusinessTime.today()) ? o.getDeadline() : BusinessTime.today();
        o.setDeadline(base.plusDays(add));
        jobOfferRepository.save(o);
        syncCatalog(o);
        audit.ok("OFFER_DEADLINE_EXTENDED", recruiter, "OFFER", o.getId(), "+" + add + " j → " + o.getDeadline());
        return toDto(o, null);
    }

    /* --------------------------------------------------------------- modération */

    /** Suspendre une offre : la vitrine s'éteint et le recruteur connaît le motif. */
    @Transactional
    public ApiDtos.JobOfferResponse adminSuspend(User admin, Long id, String reason) {
        JobOffer o = requireModeration(admin, id);
        if (o.isSuspended()) return toDto(o, null);
        String why = reason == null || reason.isBlank() ? "Offre suspendue par l'administration" : reason.trim();
        o.setSuspended(true);
        o.setPublished(false);
        o.setQuarantineReason("MODERATION: " + why);
        jobOfferRepository.save(o);
        syncCatalog(o);
        notificationService.push("offer:" + o.getId(), o.getRecruiter().getId(), "Offre suspendue",
                "« " + o.getTitle() + " » a été suspendue par la modération : " + why, "MODERATION");
        return toDto(o, null);
    }

    /** Rétablir est la seule sortie de suspension : sans elle, une offre arrêtée par erreur l'est pour toujours. */
    @Transactional
    public ApiDtos.JobOfferResponse adminRestore(User admin, Long id) {
        JobOffer o = requireModeration(admin, id);
        o.setSuspended(false);
        o.setQuarantineReason(null);
        jobOfferRepository.save(o);
        syncCatalog(o);
        notificationService.push("offer:" + o.getId(), o.getRecruiter().getId(), "Offre rétablie",
                "« " + o.getTitle() + " » n'est plus suspendue. Publiez-la de nouveau pour la remettre en vitrine.", "MODERATION");
        return toDto(o, null);
    }

    /** Retirer une offre de la vitrine sans la clôturer ni l'archiver. */
    @Transactional
    public ApiDtos.JobOfferResponse adminUnpublish(User admin, Long id) {
        JobOffer o = requireModeration(admin, id);
        o.setPublished(false);
        jobOfferRepository.save(o);
        syncCatalog(o);
        notificationService.push("offer:" + o.getId(), o.getRecruiter().getId(), "Offre retirée de la vitrine",
                "« " + o.getTitle() + " » n'apparaît plus dans la recherche. Vous pouvez la publier à nouveau.", "MODERATION");
        return toDto(o, null);
    }


    private JobOffer requireModeration(User admin, Long id) {
        if (admin == null || admin.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Modération réservée aux administrateurs");
        }
        return jobOfferRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
    }

    private JobOffer requireManaged(User recruiter, Long id) {
        JobOffer o = jobOfferRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        organizationService.assertCanTreatOffer(recruiter, o);
        return o;
    }

    /** Une offre close ou rangée n'est plus une vitrine, même si elle reste publiée côté entreprise. */
    private static boolean isHiddenFromCandidates(JobOffer o) {
        return o.getClosedAt() != null || o.getArchivedAt() != null;
    }

    private static boolean isOpenToCandidates(JobOffer o) {
        return o.isPublished() && !o.isSuspended() && !isHiddenFromCandidates(o);
    }

    /** Middleware logique : Inscription libre ≠ Publication libre + quotas formule. */
    private void assertCanPublish(User recruiter) {
        assertCanPublish(recruiter, null);
    }

    /**
     * Option B : un recruteur publie dès que son profil professionnel est complet, même sans dossier de
     * vérification approuvé ; l'offre porte alors la mention « Entreprise non vérifiée ». Le badge
     * « Entreprise vérifiée » reste décidé séparément par le dossier. Une vérification suspendue bloque la publication.
     */
    private void assertCanPublish(User recruiter, Long excludeOfferId) {
        if (recruiter.getRole() == Role.ADMINISTRATEUR) return;
        Organization org = organizationService.currentOrganization(recruiter);
        if (org != null && "SUSPENDED".equals(org.getVerificationStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "La vérification de votre entreprise est suspendue : la publication d'offres est désactivée. Contactez le support.");
        }
        if (!organizationService.isRecruiterProfileComplete(recruiter)) {
            List<String> missing = organizationService.recruiterProfileMissing(recruiter, org);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Complétez votre profil professionnel pour publier une offre"
                            + (missing.isEmpty() ? "." : " (champs manquants : " + String.join(", ", missing) + ")."));
        }
        planPolicy.assertCanPublishOffer(recruiter, org, excludeOfferId);
    }

    /** Les compétences demandées alimentent la relation N–N JobOffer ↔ Tag (un tag partagé entre offres). */
    private Set<Tag> resolveTags(String skills) {
        Set<Tag> tags = new LinkedHashSet<>();
        if (skills == null) return tags;
        for (String raw : skills.split("[,;]")) {
            String name = raw.trim();
            if (name.isEmpty() || name.length() > 64 || name.contains("(")) continue; // les langues « Français (Natif) » ne sont pas des tags
            tags.add(tagRepository.findByNameIgnoreCase(name).orElseGet(() -> {
                Tag t = new Tag();
                t.setName(name);
                return tagRepository.save(t);
            }));
        }
        return tags;
    }

    private void applyWithFraudGate(JobOffer o, ApiDtos.JobOfferRequest req, boolean wantPublish) {
        o.setTitle(req.title().trim());
        o.setDescription(req.description().trim());
        o.setRequiredSkills(skillCatalog.normaliseList(req.requiredSkills(), 500));
        o.setNiceToHaveSkills(req.niceToHaveSkills() == null || req.niceToHaveSkills().isBlank()
                ? null : skillCatalog.normaliseList(req.niceToHaveSkills(), 500));
        o.setTags(resolveTags(o.getRequiredSkills()));
        o.setLocation(normalizeLocation(req.location(), o));
        offerTerms.apply(o, req);
        if (req.askSalaryExpectation() != null) {
            o.setAskSalaryExpectation(req.askSalaryExpectation());
        }

        var scan = fraudOfferScanService.scan(req.title(), req.description());
        if (wantPublish && scan.blockPublish()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, scan.message());
        }
        if (wantPublish && scan.softFlag()) {
            o.setPublished(false);
            o.setQuarantineReason(scan.reasonCode() + ": " + String.join(", ", scan.hits()));
        } else {
            o.setPublished(wantPublish && !o.isSuspended());
            if (wantPublish) {
                o.setQuarantineReason(null);
            }
        }
    }


    /** Projection catalogue : ne doit jamais faire echouer la transaction metier. */
    private void syncCatalog(JobOffer o) {
        try {
            catalogIndexer.syncInternal(o);
        } catch (RuntimeException ex) {
            // La vitrine peut etre reconciliee ; l'ecriture offre reste prioritaire.
            org.slf4j.LoggerFactory.getLogger(JobOfferService.class)
                    .warn("Catalogue : sync interne echouee pour offre {}: {}", o != null ? o.getId() : null, ex.toString());
        }
    }


    /** Motif montré à l'utilisateur : libellé neutre si l'ancienne cause interne mentionnait des signalements. */
    private static String visibleQuarantineReason(String reason) {
        if (reason == null || reason.isBlank()) return null;
        if (reason.startsWith("SUSPENDED_BY_REPORTS")) {
            return "Offre suspendue. Consultez l'Aide ou contactez le support : support@hirelink.ma";
        }
        return reason;
    }

    private void requireRecruiter(User u) {
        if (u.getRole() != Role.RECRUTEUR && u.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux recruteurs");
        }
    }

    /** Abonnement candidat : alerte instantanée (jamais bloquante pour la publication). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CandidateOfferAlertService candidateOfferAlerts;

    private void announceToSubscribers(JobOffer o) {
        if (candidateOfferAlerts == null || o == null || o.getId() == null || !o.isPublished()) return;
        // Offre « nouvellement publiée » seulement : une republication ou une modification ne réalerte pas.
        if (o.getFirstPublishedAt() != null
                && o.getFirstPublishedAt().isBefore(java.time.Instant.now().minus(15, java.time.temporal.ChronoUnit.MINUTES))) {
            return;
        }
        Long offerId = o.getId();
        Runnable send = () -> {
            try {
                candidateOfferAlerts.announceById(offerId);
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(JobOfferService.class)
                        .warn("Alerte candidats non envoyée pour l'offre {} : {}", offerId, e.getMessage());
            }
        };
        // Après validation de la publication : une alerte en échec ne peut jamais annuler la publication.
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { send.run(); }
                    });
        } else {
            send.run();
        }
    }

    /** Vue « interne » : le board du recruteur et les actions de modération voient l'état réel de l'offre. */
    private ApiDtos.JobOfferResponse toDto(JobOffer o, User viewer) {
        return toDto(o, viewer, true, null);
    }

    /**
     * A6 : suspension et motif de quarantaine sont des informations de
     * modération. Elles ne sortent que vers un gestionnaire de l'offre ou un administrateur ; la vitrine
     * publique et le tableau de bord d'une autre organisation reçoivent ces champs neutres.
     */
    private ApiDtos.JobOfferResponse toDto(JobOffer o, User viewer, boolean moderationVisible) {
        return toDto(o, viewer, moderationVisible, null);
    }

    private ApiDtos.JobOfferResponse toDto(JobOffer o, User viewer, boolean moderationVisible,
                                           java.util.List<ApiDtos.ApplicationQuestionView> questionsOrNull) {
        Double match = null;
        List<String> matched = List.of();
        List<String> missing = List.of();
        SkillMatchingService.Compatibility breakdown = null;
        boolean matchLocked = viewer != null && viewer.getRole() == Role.CANDIDAT
                && !ma.ensat.hirelink.config.PlanSettings.candidateSeesMatch(viewer);
        if (viewer != null && viewer.getRole() == Role.CANDIDAT && !matchLocked) {
            breakdown = matchingService.evaluateIfAvailable(viewer, o);
            if (breakdown != null) {
                match = breakdown.score();
                matched = breakdown.covered();
                missing = breakdown.missing();
            }
        }
        ResponsivenessService.Signal pace = responsiveness.signalOf(o.getRecruiter().getAssignedOrgId());
        return new ApiDtos.JobOfferResponse(
                o.getId(),
                o.getTitle(),
                o.getDescription(),
                o.getRequiredSkills(),
                o.getLocation(),
                o.getContractType(),
                o.isPublished(),
                moderationVisible && o.isSuspended(),
                moderationVisible ? visibleQuarantineReason(o.getQuarantineReason()) : null,
                o.getRecruiter().getId(),
                o.getRecruiter().getFullName(),
                o.getCreatedAt(),
                match,
                companyName(o),
                companyCity(o),
                companyVerified(o),
                companyLogo(o),
                companyWebsite(o),
                companySector(o),
                pace.labelled() ? pace.medianDays() : null,
                pace.badge(),
                o.getCompensationType(),
                o.getSalaryMin(),
                o.getSalaryMax(),
                o.getSalaryPeriod(),
                o.getSalaryBasis(),
                o.getCurrency(),
                o.getDurationMonths(),
                o.getStartDate(),
                o.getStartAsap(),
                o.getAgreementRequired(),
                o.getHiringPossible(),
                o.getProbationMonths(),
                o.getSchedule(),
                o.getWorkMode(),
                o.getExperienceLevel(),
                o.getEducationLevel(),
                o.getPositions(),
                o.getDeadline(),
                o.getBenefits(),
                matched,
                missing,
                match != null && match >= PROFILE_MATCH_THRESHOLD,
                o.getNiceToHaveSkills(),
                breakdown,
                o.getClosedAt(),
                o.getArchivedAt(),
                o.getDepartment() != null ? o.getDepartment().getId() : null,
                o.getDepartment() != null ? o.getDepartment().getName() : null,
                moderationVisible && o.isBoosted(),
                SponsoredVisibilityService.isEffectivelyBoosted(o),
                moderationVisible ? o.getViewCount() : null,
                matchLocked,
                o.isAskSalaryExpectation(),
                questionsOrNull != null ? questionsOrNull : applicationQuestions.listViews(o.getId())
        );
    }

    private static boolean isExpired(JobOffer o) {
        return o.getDeadline() != null && o.getDeadline().isBefore(BusinessTime.today());
    }

    private Organization orgOf(JobOffer o) {
        return organizationService.organizationOf(o);
    }

    private String companyName(JobOffer o) {
        return organizationService.companyNameOf(o);
    }

    /** Ville de l'entreprise : sert de repli quand l'offre n'a pas de ville exploitable (lieu vide, mode de travail ou pays). */
    private String companyCity(JobOffer o) {
        Organization org = orgOf(o);
        if (org != null && org.getCity() != null && !org.getCity().isBlank()) return org.getCity().trim();
        String own = o.getRecruiter().getCity();
        return own == null ? "" : own.trim();
    }

    private static final java.util.regex.Pattern MODE_WORD =
            java.util.regex.Pattern.compile(
                    "t[ée]l[ée]travail|remote|hybride|sur site|pr[ée]sentiel|[àa] distance|onsite|full[- ]?remote",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern MODE_HYBRID =
            java.util.regex.Pattern.compile("hybride", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern MODE_ONSITE =
            java.util.regex.Pattern.compile("sur site|pr[ée]sentiel|onsite", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String canonicalMode(String segment) {
        if (MODE_HYBRID.matcher(segment).find()) return "Hybride";
        if (MODE_ONSITE.matcher(segment).find()) return "Sur site";
        return "Télétravail";
    }

    /**
     * « Maroc » n'est pas une ville. Un pays saisi comme lieu est écarté au profit de la ville de
     * l'entreprise ; le pays se déduit de cette ville à l'affichage, il n'est jamais stocké à sa place.
     */
    private String normalizeLocation(String raw, JobOffer o) {
        String value = raw == null ? "" : raw.trim();
        String city = "";
        String mode = "";
        for (String segment : value.split("[·|,/]")) {
            String s = segment.trim();
            if (s.isEmpty()) continue;
            if (MODE_WORD.matcher(s).find()) mode = canonicalMode(s);
            else if (!placeCatalog.isCountry(s)) city = s;
        }
        if (city.isEmpty()) city = companyCity(o);
        if (city.isEmpty()) return value;
        return mode.isEmpty() ? city : city + " · " + mode;
    }

    private boolean companyVerified(JobOffer o) {
        Organization org = orgOf(o);
        return (org != null && org.isVerified()) || o.getRecruiter().isCompanyVerified();
    }

    private String companyLogo(JobOffer o) {
        Organization org = orgOf(o);
        if (org != null && org.getLogoUrl() != null && !org.getLogoUrl().isBlank()) return org.getLogoUrl();
        return CompanyDirectory.logoFor(org == null ? o.getRecruiter().getCompanyIce() : org.getIce(), companyName(o));
    }

    private String companyWebsite(JobOffer o) {
        Organization org = orgOf(o);
        return org == null || org.getWebsite() == null ? "" : org.getWebsite();
    }

    private String companySector(JobOffer o) {
        Organization org = orgOf(o);
        return org == null || org.getSector() == null ? "" : org.getSector();
    }



}
