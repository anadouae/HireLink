package ma.ensat.hirelink.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.ContractType;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.service.CompanyVerificationService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SkillCatalogService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Mon profil", description = "Profil candidat, import CV, annulation et bibliothèque de CV.")
public class MeController {

    private final UserRepository userRepository;
    private final CompanyVerificationService companyVerificationService;
    private final OrganizationService organizationService;
    private final CvStorage cvStorage;
    private final SkillCatalogService skillCatalog;
    private final ma.ensat.hirelink.service.CandidateCareerService careerService;
    private final ma.ensat.hirelink.service.CvQualityService cvQualityService;
    private final ma.ensat.hirelink.service.CvImportDraftService cvImportDraftService;
    private final ma.ensat.hirelink.service.CvImportCommitService cvImportCommitService;
    private final ma.ensat.hirelink.service.CvImportRollbackService cvImportRollbackService;
    private final ma.ensat.hirelink.service.CandidateProgressService candidateProgressService;
    private final ma.ensat.hirelink.service.CandidateCvLibraryService cvLibrary;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Anciens libellés du profil (conservés en base) + codes et libellés de l'offre, même échelle de score. */
    private static final java.util.List<String> EXPERIENCE_LEVEL_LEGACY =
            java.util.List.of("Stagiaire", "Junior", "Confirmé", "Senior", "Lead", "Manager");
    private static final java.util.List<String> EXPERIENCE_LEVEL_CODES =
            java.util.List.of("NONE", "JUNIOR", "INTERMEDIATE", "SENIOR", "EXPERT");
    private static final java.util.Map<String, String> EXPERIENCE_LEVEL_LABELS = java.util.Map.of(
            "Aucune expérience requise", "NONE",
            "Débutant (moins de 2 ans)", "JUNIOR",
            "Confirmé (2 à 5 ans)", "INTERMEDIATE",
            "Senior (5 à 10 ans)", "SENIOR",
            "Expert (plus de 10 ans)", "EXPERT"
    );

    private static String normalizeExperienceLevel(String raw) {
        if (raw == null) return null;
        String level = raw.trim();
        if (level.isEmpty()) return "";
        if (EXPERIENCE_LEVEL_CODES.contains(level)) return level;
        if (EXPERIENCE_LEVEL_LABELS.containsKey(level)) return EXPERIENCE_LEVEL_LABELS.get(level);
        if (EXPERIENCE_LEVEL_LEGACY.contains(level)) return level;
        return null;
    }

    public MeController(
            UserRepository userRepository,
            CompanyVerificationService companyVerificationService,
            OrganizationService organizationService,
            CvStorage cvStorage,
            SkillCatalogService skillCatalog,
            ma.ensat.hirelink.service.CandidateCareerService careerService,
            ma.ensat.hirelink.service.CvQualityService cvQualityService,
            ma.ensat.hirelink.service.CvImportDraftService cvImportDraftService,
            ma.ensat.hirelink.service.CvImportCommitService cvImportCommitService,
            ma.ensat.hirelink.service.CvImportRollbackService cvImportRollbackService,
            ma.ensat.hirelink.service.CandidateProgressService candidateProgressService,
            ma.ensat.hirelink.service.CandidateCvLibraryService cvLibrary
    ) {
        this.userRepository = userRepository;
        this.companyVerificationService = companyVerificationService;
        this.organizationService = organizationService;
        this.cvStorage = cvStorage;
        this.skillCatalog = skillCatalog;
        this.careerService = careerService;
        this.cvQualityService = cvQualityService;
        this.cvImportDraftService = cvImportDraftService;
        this.cvImportCommitService = cvImportCommitService;
        this.cvImportRollbackService = cvImportRollbackService;
        this.candidateProgressService = candidateProgressService;
        this.cvLibrary = cvLibrary;
    }

    @Operation(summary = "Candidate progress")
    @PostMapping("/progress")
    public java.util.Map<String, Object> candidateProgress(
            @AuthenticationPrincipal User user,
            @RequestBody(required = false) java.util.Map<String, Object> projection
    ) {
        return candidateProgressService.calculate(user, projection);
    }

    @Operation(summary = "Save cv draft")
    @PostMapping(value = "/cv-draft", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public java.util.Map<String, Object> saveCvDraft(
            @AuthenticationPrincipal User user,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "payload", required = false) String payload,
            @RequestParam(value = "step", required = false) String step,
            @RequestParam(value = "expectedUpdatedAt", required = false) String expectedUpdatedAt
    ) {
        return cvImportDraftService.save(user, file, payload, step, expectedUpdatedAt);
    }

    @Operation(summary = "Get cv draft")
    @GetMapping("/cv-draft")
    public java.util.Map<String, Object> getCvDraft(@AuthenticationPrincipal User user) {
        return cvImportDraftService.get(user);
    }

    @Operation(summary = "Get cv draft file")
    @GetMapping("/cv-draft/file")
    public ResponseEntity<Resource> getCvDraftFile(@AuthenticationPrincipal User user) {
        var file = cvImportDraftService.file(user);
        String name = file.fileName() == null ? "cv-draft" : file.fileName().replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType(file.mediaType()))
                .body(file.resource());
    }

    @Operation(summary = "Delete cv draft")
    @DeleteMapping("/cv-draft")
    public java.util.Map<String, Object> deleteCvDraft(@AuthenticationPrincipal User user) {
        cvImportDraftService.delete(user);
        return java.util.Map.of("deleted", true);
    }

    @Operation(summary = "Enregistrer l'import CV dans le profil")
    @PostMapping(value = "/cv/commit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public java.util.Map<String, Object> commitCvImport(
            @AuthenticationPrincipal User user,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "payload") String payload
    ) {
        return cvImportCommitService.commit(user, file, payload);
    }

    @Operation(summary = "Indiquer si le dernier import CV est encore annulable (7 jours)")
    @GetMapping("/cv/cancelable-import")
    public java.util.Map<String, Object> cancelableCvImport(@AuthenticationPrincipal User user) {
        return cvImportRollbackService.cancelable(user);
    }

    @Operation(summary = "Annuler le dernier import CV et restaurer l'état précédent")
    @PostMapping("/cv/cancel-import")
    public java.util.Map<String, Object> cancelCvImport(
            @AuthenticationPrincipal User user,
            @RequestBody(required = false) java.util.Map<String, Object> body
    ) {
        Object rawVersionId = body == null ? null : body.get("versionId");
        if (!(rawVersionId instanceof Number versionId) || versionId.longValue() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Version d’import invalide");
        }
        return cvImportRollbackService.cancel(user, versionId.longValue());
    }

    /** Bibliothèque multi-CV (T01). */
    @Operation(summary = "List cvs")
    @GetMapping("/cvs")
    public java.util.List<java.util.Map<String, Object>> listCvs(@AuthenticationPrincipal User user) {
        return cvLibrary.list(user);
    }

    @Operation(summary = "Upload cv library")
    @PostMapping(value = "/cvs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public java.util.Map<String, Object> uploadCvLibrary(
            @AuthenticationPrincipal User user,
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "label", required = false) String label,
            @RequestParam(value = "primary", defaultValue = "false") boolean primary
    ) {
        return cvLibrary.upload(user, file, label, primary);
    }

    @Operation(summary = "Patch cv library")
    @PatchMapping("/cvs/{id}")
    public java.util.Map<String, Object> patchCvLibrary(
            @AuthenticationPrincipal User user,
            @PathVariable Long id,
            @RequestBody java.util.Map<String, Object> body
    ) {
        if (body != null && body.containsKey("label")) {
            return cvLibrary.rename(user, id, body.get("label") == null ? "" : String.valueOf(body.get("label")));
        }
        if (body != null && Boolean.TRUE.equals(body.get("primary"))) {
            return cvLibrary.setPrimary(user, id);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indiquez label ou primary");
    }

    @Operation(summary = "Download cv library")
    @GetMapping("/cvs/{id}/file")
    public ResponseEntity<Resource> downloadCvLibrary(@AuthenticationPrincipal User user, @PathVariable Long id) {
        var cv = cvLibrary.loadFile(user, id);
        String name = cv.filename() == null ? "cv" : cv.filename().replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType(cv.mediaType()))
                .body(cv.resource());
    }

    @Operation(summary = "Delete cv library")
    @DeleteMapping("/cvs/{id}")
    public java.util.Map<String, Object> deleteCvLibrary(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return cvLibrary.delete(user, id);
    }

    /** Le candidat confirme les sections. Elles entrent dans le profil seulement ici. */
    @Operation(summary = "Save cv")
    @PostMapping(value = "/cv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiDtos.UserProfile saveCv(
            @AuthenticationPrincipal User user,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "sections", required = false) String sections
    ) {
        if (user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        String json = normalizeSections(sections);
        boolean hasFile = file != null && !file.isEmpty();
        if (!hasFile && (user.getCvStorageName() == null || user.getCvStorageName().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez un CV à confirmer");
        }
        try {
            if (hasFile) {
                cvLibrary.retainCurrentProfileCv(user);
                String stored = cvStorage.save("profiles", file.getOriginalFilename(), file.getBytes());
                user.setCvStorageName(stored);
                user.setCvFileName(ma.ensat.hirelink.service.FileSignature.safeName(file.getOriginalFilename()));
            }
            if (json != null) {
                user.setCvSections(json);
                String skillLine = skillLine(json);
                if (!skillLine.isBlank()) {
                    user.setSkills(mergeSkills(user.getSkills(), skillLine));
                }
            }
            boolean complete = user.getFullName() != null && !user.getFullName().isBlank()
                    && user.getSkills() != null && !user.getSkills().isBlank()
                    && user.getSoughtRoles() != null && !user.getSoughtRoles().isBlank();
            user.setProfileComplete(complete);
            userRepository.save(user);
            cvLibrary.syncPrimaryFromUser(user);
            return toProfile(user);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Enregistrement du CV impossible");
        }
    }

    @Operation(summary = "Download cv")
    @GetMapping("/cv")
    public ResponseEntity<Resource> downloadCv(@AuthenticationPrincipal User user) {
        if (user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        if (user.getCvStorageName() == null || user.getCvStorageName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aucun CV enregistré");
        }
        Resource resource = cvStorage.load(user.getCvStorageName());
        if (resource == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier CV introuvable");
        }
        String name = user.getCvFileName() == null ? "cv" : user.getCvFileName().replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType(cvStorage.mediaType(user.getCvStorageName())))
                .body(resource);
    }

    /** Suppression du CV principal du compte (pas des candidatures déjà envoyées). */
    @Operation(summary = "Delete cv")
    @DeleteMapping("/cv")
    public java.util.Map<String, Object> deleteCv(@AuthenticationPrincipal User user) {
        if (user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        var primary = cvLibrary.list(user).stream().filter(m -> Boolean.TRUE.equals(m.get("primary"))).findFirst();
        if (primary.isPresent()) {
            cvLibrary.delete(user, ((Number) primary.get().get("id")).longValue());
        } else {
            String stored = user.getCvStorageName();
            if (stored != null && !stored.isBlank()) {
                cvStorage.delete(stored);
            }
            user.setCvStorageName(null);
            user.setCvFileName(null);
            userRepository.save(user);
        }
        return java.util.Map.of(
                "deleted", true,
                "message", "CV retiré de votre espace. Les candidatures déjà envoyées conservent leur pièce jointe."
        );
    }

    @Operation(summary = "Career")
    @GetMapping("/career")
    public java.util.Map<String, Object> career(@AuthenticationPrincipal User user) {
        return careerService.get(user);
    }

    @Operation(summary = "Save career")
    @PutMapping("/career")
    public java.util.Map<String, Object> saveCareer(@AuthenticationPrincipal User user,
                                                    @RequestBody java.util.Map<String, Object> body) {
        return careerService.save(user, body == null ? java.util.Map.of() : body);
    }

    @Operation(summary = "Cv quality")
    @GetMapping("/cv-quality")
    public java.util.Map<String, Object> cvQuality(@AuthenticationPrincipal User user) {
        if (user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        return cvQualityService.assess(user);
    }

    @Operation(summary = "Profil de l'utilisateur connecté")
    @GetMapping
    public ApiDtos.UserProfile me(@AuthenticationPrincipal User user) {
        return toProfile(user);
    }

    @Operation(summary = "Mettre à jour une ressource")
    @PatchMapping
    public ApiDtos.UserProfile update(
            @AuthenticationPrincipal User user,
            @jakarta.validation.Valid @RequestBody ApiDtos.UpdateProfile body
    ) {
        if (body.fullName() != null && !body.fullName().isBlank()) {
            user.setFullName(body.fullName().trim());
        }
        if (body.skills() != null) {
            user.setSkills(skillCatalog.normaliseList(body.skills(), 500));
        }
        if (body.company() != null) {
            user.setCompany(body.company().trim());
        }
        if (body.soughtRoles() != null) {
            user.setSoughtRoles(body.soughtRoles().trim());
        }
        if (body.preferredLocations() != null) {
            user.setPreferredLocations(body.preferredLocations().trim());
        }
        if (body.experienceLevel() != null) {
            String level = normalizeExperienceLevel(body.experienceLevel());
            if (level == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Niveau d'expérience hors liste. Choisissez une valeur de l'échelle de l'offre (Aucune expérience requise, Débutant, Confirmé, Senior, Expert). Les anciens libellés du profil restent acceptés.");
            }
            user.setExperienceLevel(level.isEmpty() ? null : level);
        }
        if (body.companyPresentation() != null) {
            String bio = body.companyPresentation().trim();
            user.setCompanyPresentation(bio.length() > 800 ? bio.substring(0, 800) : bio);
        }
        if (body.firstName() != null && !body.firstName().isBlank()) user.setFirstName(body.firstName().trim());
        if (body.lastName() != null && !body.lastName().isBlank()) user.setLastName(body.lastName().trim());
        if (user.getFirstName() != null && user.getLastName() != null
                && !user.getFirstName().isBlank() && !user.getLastName().isBlank()) {
            String fullName = user.getFirstName().trim() + " " + user.getLastName().trim();
            user.setFullName(fullName.length() > 160 ? fullName.substring(0, 160) : fullName);
        }
        if (body.phone() != null) user.setPhone(body.phone().trim());
        if (body.phoneCountry() != null) user.setPhoneCountry(body.phoneCountry().trim());
        if (body.city() != null && !body.city().isBlank()) {
            user.setCity(body.city().trim());
        }
        if (body.nationality() != null) user.setNationality(body.nationality().trim());
        if (body.birthDate() != null && !body.birthDate().isBlank()) {
            try {
                user.setBirthDate(java.time.LocalDate.parse(body.birthDate().trim()));
            } catch (java.time.format.DateTimeParseException ignored) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date de naissance invalide");
            }
        }
        if (body.school() != null) user.setSchool(body.school().trim());
        if (body.educationDomain() != null) user.setEducationDomain(body.educationDomain().trim());
        if (body.graduationYear() != null) user.setGraduationYear(body.graduationYear());
        if (body.workMode() != null) user.setWorkMode(body.workMode().trim());
        if (body.gender() != null) user.setGender(body.gender().trim());
        if (body.availability() != null) user.setAvailability(body.availability().trim());
        if (body.emailNotifications() != null) user.setEmailNotifications(body.emailNotifications());
        if (body.jobTitle() != null) {
            String t = body.jobTitle().trim();
            user.setJobTitle(t.isBlank() ? null : t);
        }
        if (body.country() != null) {
            String c = body.country().trim();
            user.setCountry(c.isBlank() ? null : c);
        }
        if (user.getRole() == Role.RECRUTEUR && body.companyIce() != null && !body.companyIce().isBlank()) {
            var v = companyVerificationService.verify(
                    body.companyIce(),
                    body.company() != null && !body.company().isBlank()
                            ? body.company()
                            : (user.getCompany() != null ? user.getCompany() : ""),
                    user.getId(),
                    user.getEmail()
            );
            // Option B : renseigner un ICE ne donne jamais le badge ; seul un dossier approuvé le décide.
            user.setCompanyIce(v.ice());
            if (v.companyName() != null && !v.companyName().isBlank()) user.setCompany(v.companyName());
        }
        boolean wasComplete = user.isProfileComplete();
        boolean complete = user.getFullName() != null && !user.getFullName().isBlank();
        if (user.getRole() == Role.CANDIDAT) {
            complete = complete
                    && user.getSkills() != null && !user.getSkills().isBlank()
                    && user.getSoughtRoles() != null && !user.getSoughtRoles().isBlank();
        }
        if (user.getRole() == Role.RECRUTEUR) {
            // Profil « complet » = profil professionnel renseigné (Option B) ; badge vérifié = dossier approuvé (séparé).
            ma.ensat.hirelink.model.Organization org = organizationService.currentOrganization(user);
            complete = complete && organizationService.recruiterProfileMissing(user, org).isEmpty();
        }
        user.setProfileComplete(wasComplete || complete);
        userRepository.save(user);
        if (user.getRole() == Role.RECRUTEUR) {
            organizationService.syncFromRecruiter(user);
        }
        return toProfile(user);
    }

    private ApiDtos.UserProfile toProfile(User u) {
        String vs = u.getVerificationStatus();
        if (vs == null || vs.isBlank()) {
            vs = u.isCompanyVerified() ? "REGISTRY_MATCH" : "PENDING";
        }
        return new ApiDtos.UserProfile(
                u.getId(),
                u.getEmail(),
                u.getFullName(),
                u.getRole().name(),
                u.isMustSetPassword(),
                u.isEmailVerified(),
                u.isProfileComplete(),
                u.getSkills(),
                u.getCompany(),
                u.getCompanyIce(),
                u.isCompanyVerified(),
                vs,
                u.getSoughtRoles(),
                u.getPreferredLocations(),
                u.getExperienceLevel(),
                u.getCreatedAt(),
                u.getCvFileName(),
                u.getCvSections(),
                u.getCompanyPresentation(),
                u.getFirstName(),
                u.getLastName(),
                u.getPhone(),
                u.getCity(),
                u.getNationality(),
                u.getBirthDate(),
                u.getJobTitle(),
                u.getPhoneCountry(),
                u.getGender(),
                u.getAvailability(),
                u.getSchool(),
                u.getEducationDomain(),
                u.getGraduationYear(),
                u.getWorkMode(),
                u.isEmailNotifications(),
                u.getCountry(),
                u.getPendingEmail()
        );
    }

    private String normalizeSections(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (!trimmed.startsWith("{")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sections illisibles");
        }
        return trimmed.length() > 8000 ? trimmed.substring(0, 8000) : trimmed;
    }

    private String skillLine(String json) {
        try {
            var skills = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json).get("skills");
            return skills == null || skills.isNull() ? "" : skills.asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private String mergeSkills(String current, String extra) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String part : (current == null ? "" : current).split("[,;]")) {
            String item = part.trim();
            if (!item.isEmpty()) set.add(item);
        }
        for (String part : extra.split("[,;]")) {
            String item = part.trim();
            if (!item.isEmpty()) set.add(item);
        }
        return String.join(", ", set);
    }
}
