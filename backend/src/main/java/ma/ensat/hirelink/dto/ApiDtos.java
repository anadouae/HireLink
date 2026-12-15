package ma.ensat.hirelink.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ma.ensat.hirelink.model.ApplicationStatus;
import ma.ensat.hirelink.model.CompensationType;
import ma.ensat.hirelink.model.EducationLevel;
import ma.ensat.hirelink.model.ExperienceLevel;
import ma.ensat.hirelink.model.PayBasis;
import ma.ensat.hirelink.model.PayPeriod;
import ma.ensat.hirelink.model.WorkMode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class ApiDtos {

    public record UserProfile(
            Long id,
            String email,
            String fullName,
            String role,
            boolean mustSetPassword,
            boolean emailVerified,
            boolean profileComplete,
            String skills,
            String company,
            String companyIce,
            boolean companyVerified,
            String verificationStatus,
            String soughtRoles,
            String preferredLocations,
            String experienceLevel,
            Instant createdAt,
            String cvFileName,
            String cvSections,
            String companyPresentation,
            String firstName,
            String lastName,
            String phone,
            String city,
            String nationality,
            LocalDate birthDate,
            String jobTitle,
            String phoneCountry,
            String gender,
            String availability,
            String school,
            String educationDomain,
            Integer graduationYear,
            String workMode,
            boolean emailNotifications,
            String country,
            String pendingEmail
    ) {}

    public record UpdateProfile(
            @Size(max = 120) String fullName,
            @Size(max = 500) String skills,
            @Size(max = 120) String company,
            @Size(max = 20) String companyIce,
            @Size(max = 400) String soughtRoles,
            @Size(max = 300) String preferredLocations,
            @Size(max = 40) String experienceLevel,
            @Size(max = 800) String companyPresentation,
            @Size(max = 80) String firstName,
            @Size(max = 80) String lastName,
            @Size(max = 30) String phone,
            @Size(max = 8) String phoneCountry,
            @Size(max = 80) String city,
            @Size(max = 60) String nationality,
            @Size(max = 10) String birthDate,
            @Size(max = 160) String school,
            @Size(max = 120) String educationDomain,
            @Min(1950) @Max(2100) Integer graduationYear,
            @Size(max = 40) String workMode,
            @Size(max = 20) String gender,
            @Size(max = 40) String availability,
            Boolean emailNotifications,
            @Size(max = 120) String jobTitle,
            @Size(max = 80) String country
    ) {}

    public record JobOfferRequest(
            @NotBlank @Size(min = 3, max = 160) String title,
            @NotBlank @Size(max = 10000) String description,
            @Size(max = 500) String requiredSkills,
            @Size(max = 120) String location,
            @NotBlank @Size(max = 40) String contractType,
            boolean published,
            CompensationType compensationType,
            @Min(0) @Max(10_000_000) Integer salaryMin,
            @Min(0) @Max(10_000_000) Integer salaryMax,
            PayPeriod salaryPeriod,
            PayBasis salaryBasis,
            @Pattern(regexp = "MAD|EUR|USD") String currency,
            @Min(1) @Max(60) Integer durationMonths,
            LocalDate startDate,
            Boolean startAsap,
            Boolean agreementRequired,
            Boolean hiringPossible,
            @Min(0) @Max(12) Integer probationMonths,
            @Size(max = 120) String schedule,
            WorkMode workMode,
            ExperienceLevel experienceLevel,
            EducationLevel educationLevel,
            @Min(1) @Max(500) Integer positions,
            LocalDate deadline,
            @Size(max = 400) String benefits,
            @Size(max = 500) String niceToHaveSkills,
            /** Département interne (T07) — null = sans département. */
            Long departmentId,
            /** Pipeline préparé dans l'assistant (création seulement) ; null = 4 étapes par défaut. */
            @jakarta.validation.Valid @Size(max = 20) java.util.List<PipelineStageDraft> pipelineStages,
            /** Questions au candidat (formulaire de candidature), pas les étapes du pipeline. */
            @jakarta.validation.Valid @Size(max = 15) java.util.List<ApplicationQuestionDraft> applicationQuestions,
            /** null = conserver la valeur existante ; à la création, défaut true. */
            Boolean askSalaryExpectation
    ) {
        /** Constructeur historique (sans pipeline ni questions) : conservé pour les appels existants. */
        public JobOfferRequest(String title, String description, String requiredSkills, String location,
                               String contractType, boolean published, CompensationType compensationType,
                               Integer salaryMin, Integer salaryMax, PayPeriod salaryPeriod, PayBasis salaryBasis,
                               String currency, Integer durationMonths, LocalDate startDate, Boolean startAsap,
                               Boolean agreementRequired, Boolean hiringPossible, Integer probationMonths,
                               String schedule, WorkMode workMode, ExperienceLevel experienceLevel,
                               EducationLevel educationLevel, Integer positions, LocalDate deadline,
                               String benefits, String niceToHaveSkills, Long departmentId) {
            this(title, description, requiredSkills, location, contractType, published, compensationType,
                    salaryMin, salaryMax, salaryPeriod, salaryBasis, currency, durationMonths, startDate, startAsap,
                    agreementRequired, hiringPossible, probationMonths, schedule, workMode, experienceLevel,
                    educationLevel, positions, deadline, benefits, niceToHaveSkills, departmentId, null, null, null);
        }
    }

    /** Étape du pipeline préparée à la création d'une offre ; systemCode null = étape personnalisée. */
    public record PipelineStageDraft(
            @Size(max = 200) String label,
            @Size(max = 200) String candidateLabel,
            @Size(max = 32) String systemCode
    ) {}

    /** Question de candidature saisie par le recruteur (libellé + choix). */
    public record ApplicationQuestionDraft(
            @Size(max = 200) String question,
            @Size(max = 10) java.util.List<@Size(max = 120) String> choices
    ) {}

    public record ApplicationQuestionView(
            Long id,
            String question,
            int positionIndex,
            java.util.List<String> choices
    ) {}

    public record ApplicationQuestionAnswerDraft(
            Long questionId,
            @Size(max = 200) String choice
    ) {}

    public record ApplicationQuestionAnswerView(
            Long questionId,
            String question,
            String choice
    ) {}

    public record JobOfferResponse(
            Long id,
            String title,
            String description,
            String requiredSkills,
            String location,
            String contractType,
            boolean published,
            boolean suspended,
            String quarantineReason,
            Long recruiterId,
            String recruiterName,
            Instant createdAt,
            Double matchScore,
            String companyName,
            String companyCity,
            boolean companyVerified,
            String companyLogo,
            String companyWebsite,
            String companySector,
            /** Vélocité mesurée de l'entreprise (jamais une promesse) : médiane en jours et distinction. */
            Double responseMedianDays,
            String responsiveness,
            CompensationType compensationType,
            Integer salaryMin,
            Integer salaryMax,
            PayPeriod salaryPeriod,
            PayBasis salaryBasis,
            String currency,
            Integer durationMonths,
            LocalDate startDate,
            Boolean startAsap,
            Boolean agreementRequired,
            Boolean hiringPossible,
            Integer probationMonths,
            String schedule,
            WorkMode workMode,
            ExperienceLevel experienceLevel,
            EducationLevel educationLevel,
            Integer positions,
            LocalDate deadline,
            String benefits,
            /** Compétences demandées que le candidat possède / n'a pas ; vides pour les autres lecteurs. */
            List<String> matchedSkills,
            List<String> missingSkills,
            boolean matchesProfile,
            String niceToHaveSkills,
            /** Détail du score par critère (lecteur candidat uniquement), sinon {@code null}. */
            ma.ensat.hirelink.service.SkillMatchingService.Compatibility matchBreakdown,
            /** Cycle de vie côté entreprise : {@code null} tant que l'offre n'est ni clôturée ni archivée. */
            Instant closedAt,
            Instant archivedAt,
            Long departmentId,
            String departmentName,
            /** HireLink Pro : interrupteur « mis en avant » posé par le recruteur. */
            boolean boosted,
            /** Mise en avant réellement active (Pro + stock de vues sponsorisées restant). */
            boolean sponsoredActive,
            /** Nombre de consultations de la fiche par des candidats (visible par l'entreprise). */
            Long viewCount,
            /** Candidat Gratuit : score et correspondance réservés au Pro. */
            boolean matchLocked,
            /** Si vrai, le candidat peut indiquer ses prétentions en postulant. */
            boolean askSalaryExpectation,
            /** Questions de candidature de cette offre ; liste vide s'il n'y en a pas. */
            java.util.List<ApplicationQuestionView> applicationQuestions
    ) {}

    public record ApplyRequest(
            @NotNull(message = "obligatoire (identifiant numérique d'une offre HireLink)")
            Long jobOfferId,
            @Size(max = 20) String cvSource,
            @Size(max = 160) String cvFileName,
            /** Identifiant d'un CV de la bibliothèque (cvSource=LIBRARY). */
            Long cvId,
            @Size(max = 5000) String coverLetter,
            @Size(max = 20000) String cvSections,
            /** Disponibilité, préavis, prétentions salariales… (JSON, facultatif). */
            @Size(max = 4000) String details,
            @jakarta.validation.Valid @Size(max = 15) java.util.List<ApplicationQuestionAnswerDraft> questionAnswers
    ) {
        public ApplyRequest(Long jobOfferId, String cvSource, String cvFileName, Long cvId,
                            String coverLetter, String cvSections, String details) {
            this(jobOfferId, cvSource, cvFileName, cvId, coverLetter, cvSections, details, null);
        }
    }

    public record ApplicationResponse(
            Long id,
            Long jobOfferId,
            String jobTitle,
            Long candidateId,
            String candidateName,
            String candidateEmail,
            String candidateSkills,
            ApplicationStatus status,
            Double matchScore,
            String rejectionReason,
            String refusalReasonCode,
            String cvSource,
            String cvFileName,
            String coverLetter,
            String interviewType,
            Instant interviewAt,
            String interviewLocation,
            String interviewNotes,
            String interviewKind,
            Integer interviewDurationMinutes,
            String interviewTimeZone,
            String interviewVideoUrl,
            String interviewMapUrl,
            String interviewParticipants,
            String interviewStatus,
            String interviewCancelReason,
            String advanceNote,
            Long assignedHmUserId,
            Instant submittedAt,
            Instant updatedAt,
            Instant responseDeadline,
            Integer slaDays,
            Long slaRemainingDays,
            boolean slaBreached,
            /** Vélocité mesurée de l'entreprise — ce que le candidat voit, à la place du délai promis. */
            Double responseMedianDays,
            String responsiveness,
            String cvSections,
            boolean hasCvFile,
            /** Détail du score par critère, recalculé sur le profil et l'offre actuels. */
            ma.ensat.hirelink.service.SkillMatchingService.Compatibility matchBreakdown,
            /** Réponses du candidat au moment de postuler (JSON) ; {@code null} pour les anciennes candidatures. */
            String applicationDetails,
            /** Valeur écrite au dépôt. Elle n'est pas recalculée. Elle peut provenir d'un ancien calcul. */
            Double matchScoreAtSubmission,
            /** Même valeur que {@code matchScore} : score actuel, ou {@code null} si le matching n'est pas disponible. */
            Double currentMatchScore,
            boolean matchingAvailable,
            /** Vague 4 : TO_SCHEDULE | SCHEDULED | CANCELLED | NONE — jamais une date inventée. */
            String interviewPlanningState,
            /** Étape pipeline personnalisée (T04). */
            Long pipelineStageId,
            /** Libellé recruteur de l'étape. */
            String stageLabel,
            /** Libellé public pour le candidat (sans notes internes). */
            String candidateStageLabel,
            /** Badge « Pro » côté recruteur : abonnement candidat actif. Repère visuel, n'influence aucun tri. */
            boolean candidatePro,
            /** Score non transmis : formule du lecteur (recruteur Gratuit ou candidat Gratuit). */
            boolean matchLocked,
            /** Réponses aux questions de l'offre ; liste vide s'il n'y en a pas. */
            java.util.List<ApplicationQuestionAnswerView> questionAnswers,
            String candidateSchool,
            String candidateEducationDomain,
            Integer candidateGraduationYear,
            String candidateExperienceLevel,
            /** Entreprise de l'offre : filtre « Entreprise » de Mes candidatures. */
            String organizationName,
            /** Lieu de l'offre : filtre « Localisation ». */
            String offerLocation,
            /** Type de contrat de l'offre : filtre « Type de contrat ». */
            String offerContractType,
            /** Secteur déclaré par l'entreprise : filtre « Domaine ». */
            String offerSector
    ) {}

    /** Vélocité mesurée du recruteur sur ses propres offres ; {@code badge} vide sous l'échantillon minimum. */
    public record PaceSignal(int answered, double medianDays, String badge) {}

    /** Planification ou report d'un entretien. {@code startsAt} est l'heure locale du fuseau {@code timeZone}. */
    public record InterviewRequest(
            @NotBlank @Size(max = 16) String type,
            @NotBlank @Size(max = 16) String kind,
            @NotNull LocalDateTime startsAt,
            @Size(max = 40) String timeZone,
            @Min(10) @Max(480) Integer durationMinutes,
            @Size(max = 255) String location,
            @Size(max = 300) @Pattern(regexp = "^$|https?://\\S+") String mapUrl,
            @Size(max = 300) @Pattern(regexp = "^$|https?://\\S+") String videoUrl,
            @Size(max = 300) String participants,
            @Size(max = 1000) String instructions
    ) {}

    public record CancelInterviewRequest(@NotBlank @Size(max = 300) String reason) {}

    public record AdvanceRequest(
            @NotNull ApplicationStatus status,
            @Size(max = 600) String rejectionReason,
            /** Note d’étape, ou message de refus envoyé au candidat (refus). */
            @Size(max = 4000) String advanceNote,
            Boolean confirmIdentity,
            Boolean confirmCvReviewed,
            Boolean confirmSlaAware,
            /** Déplacement vers une étape personnalisée de l'offre (T04). */
            Long stageId
    ) {}

    public record AdminStats(
            long users,
            long candidates,
            long recruiters,
            long offers,
            long applications,
            long publishedOffers
    ) {}
}
