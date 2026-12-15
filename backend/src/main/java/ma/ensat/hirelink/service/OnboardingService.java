package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parcours d'entrée par rôle : ce qui est fait, ce qui reste à faire, et la bannière persistante
 * affichée en haut des pages (navbar). Les règles de droit restent côté serveur (publication,
 * visibilité, matching) ; ce service ne fait que les expliquer sans mentir.
 */
@Service
public class OnboardingService {

    private final SkillMatchingService matchingService;
    private final OrganizationService organizationService;
    private final VerificationService verificationService;
    private final TrainerRepository trainerRepository;
    private final JobOfferRepository jobOfferRepository;
    private final VerificationCaseRepository verificationCases;
    private final ApplicationRepository applicationRepository;

    public OnboardingService(SkillMatchingService matchingService,
                             OrganizationService organizationService,
                             VerificationService verificationService,
                             TrainerRepository trainerRepository,
                             JobOfferRepository jobOfferRepository,
                             VerificationCaseRepository verificationCases,
                             ApplicationRepository applicationRepository) {
        this.matchingService = matchingService;
        this.organizationService = organizationService;
        this.verificationService = verificationService;
        this.trainerRepository = trainerRepository;
        this.jobOfferRepository = jobOfferRepository;
        this.verificationCases = verificationCases;
        this.applicationRepository = applicationRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> state(User user) {
        if (user == null) return Map.of();
        return switch (user.getRole()) {
            case CANDIDAT -> candidate(user);
            case RECRUTEUR -> recruiter(user);
            case FORMATEUR -> expert(user);
            case ADMINISTRATEUR -> admin(user);
        };
    }

    private Map<String, Object> candidate(User user) {
        boolean hasProfile = matchingService.hasProfileData(user);
        boolean hasApplication = user.getId() != null
                && !applicationRepository.findByCandidateId(user.getId()).isEmpty();
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("account", "Compte créé",
                "E-mail vérifié et mot de passe défini.", true, false, null, null));
        steps.add(step("profile", "Profil complété",
                hasProfile
                        ? "Compétences, langues, expériences ou formations renseignées : la correspondance avec les offres est calculée."
                        : "Ajoutez au moins une compétence, une langue, une expérience ou une formation confirmée pour calculer la correspondance avec les offres. Facultatif pour postuler.",
                hasProfile, false,
                hasProfile ? null : "Compléter mon profil", hasProfile ? null : "candidate-profile.html"));
        steps.add(step("offers", "Postuler à une offre",
                hasApplication
                        ? "Vous avez déjà envoyé au moins une candidature. Vous pouvez continuer à parcourir les offres."
                        : "Parcourez les offres publiques et envoyez votre première candidature, avec ou sans correspondance calculée.",
                hasApplication, false,
                hasApplication ? null : "Parcourir les offres", hasApplication ? null : "candidate.html"));

        Map<String, Object> banner = null;
        if (!hasProfile) {
            banner = banner("info",
                    "Complétez votre profil pour activer la correspondance",
                    "Sans compétences, langues, expériences ou formations, aucune correspondance n'est calculée — même avec l'abonnement Pro. Les offres restent accessibles et vous pouvez postuler.",
                    "Compléter mon profil", "candidate-profile.html");
        }
        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("hasProfileData", hasProfile);
        flags.put("hasApplication", hasApplication);
        return result("CANDIDAT", !hasProfile, hasProfile && hasApplication, banner,
                "Parcours candidat",
                "Complétez votre profil pour activer la correspondance, puis postulez à une offre. Postuler reste possible sans profil.",
                steps, flags);
    }

    private Map<String, Object> recruiter(User user) {
        Organization org = organizationService.currentOrganization(user);
        boolean verified = (org != null && org.isVerified()) || user.isCompanyVerified();
        List<String> missing = organizationService.recruiterProfileMissing(user, org);
        boolean profileDone = missing.isEmpty();
        String orgStatus = org != null && org.getVerificationStatus() != null
                ? org.getVerificationStatus() : "PENDING";
        String caseStatus = verificationCases
                .findByUserIdAndCaseType(user.getId(), VerificationService.RECRUITER)
                .map(VerificationCase::getStatus)
                .orElse(null);
        boolean suspended = "SUSPENDED".equals(orgStatus) || VerificationService.SUSPENDED.equals(caseStatus);
        boolean hasPublishedOffer = false;
        if (org != null && org.getId() != null) {
            for (JobOffer o : jobOfferRepository.findByOrganizationId(org.getId())) {
                if (o.isPublished() && !o.isSuspended()
                        && o.getClosedAt() == null && o.getArchivedAt() == null) {
                    hasPublishedOffer = true;
                    break;
                }
            }
        }

        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("account", "Compte créé",
                "E-mail vérifié, mot de passe défini, espace entreprise prêt.", true, false, null, null));
        steps.add(step("profile", "Profil professionnel complété",
                profileDone
                        ? "Nom, entreprise, fonction, téléphone et ville sont renseignés."
                        : "Champs manquants : " + String.join(", ", missing)
                                + ". Ils sont nécessaires pour publier une offre.",
                profileDone, false,
                profileDone ? null : "Compléter mon profil", profileDone ? null : "parcours.html#profil-recruteur"));
        steps.add(step("publish", "Publier une offre",
                !profileDone
                        ? "Complétez d'abord votre profil professionnel. Ensuite, vous pourrez publier une offre, même sans vérification : elle portera la mention « Entreprise non vérifiée »."
                        : "Vous pouvez publier une offre dès maintenant. Tant que l'entreprise n'est pas vérifiée, l'offre porte la mention « Entreprise non vérifiée ».",
                hasPublishedOffer, false, "Nouvelle offre", "recruiter-offers.html#new"));
        steps.add(step("verification", "Vérification de l'entreprise (badge)",
                recruiterVerificationText(verified, suspended, orgStatus, caseStatus),
                verified, true, "Ouvrir mon dossier", "verification.html"));

        Map<String, Object> banner = null;
        if (suspended) {
            banner = banner("danger",
                    "Vérification de l'entreprise suspendue",
                    "La publication d'offres est désactivée pour votre entreprise. Contactez le support pour faire réexaminer la vérification.",
                    "Voir mon parcours", "parcours.html");
        } else if (!profileDone) {
            banner = banner("warning",
                    "Complétez votre profil professionnel pour publier vos offres",
                    "Il manque : " + String.join(", ", missing)
                            + ". Dès que ces informations sont renseignées, vous pouvez publier une offre (mention « Entreprise non vérifiée » tant que l'entreprise n'est pas vérifiée).",
                    "Compléter mon profil", "parcours.html#profil-recruteur");
        } else if (!verified) {
            banner = banner("info",
                    "Votre entreprise n'est pas encore vérifiée",
                    "Vous pouvez publier vos offres dès maintenant : elles portent la mention « Entreprise non vérifiée ». Demandez la vérification pour obtenir le badge « Entreprise vérifiée » sur vos offres et votre fiche.",
                    "Voir mon parcours", "parcours.html");
        }
        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("profileComplete", profileDone);
        flags.put("profileMissing", missing);
        flags.put("organizationVerified", verified);
        flags.put("organizationStatus", orgStatus);
        flags.put("suspended", suspended);
        flags.put("canPublish", profileDone && !suspended);
        flags.put("hasPublishedOffer", hasPublishedOffer);
        return result("RECRUTEUR", banner != null, profileDone && verified, banner,
                "Parcours recruteur",
                "De l'inscription à la publication : profil professionnel, offres, puis vérification facultative pour le badge.",
                steps, flags);
    }

    private static String recruiterVerificationText(boolean verified, boolean suspended,
                                                    String orgStatus, String caseStatus) {
        if (verified) {
            return "Entreprise vérifiée : le badge « Entreprise vérifiée » apparaît sur vos offres et votre fiche.";
        }
        if (suspended) {
            return "Vérification suspendue : la publication d'offres est désactivée. Contactez le support pour la faire réexaminer.";
        }
        String state = caseStatus != null ? caseStatus : orgStatus;
        if (VerificationService.PENDING.equals(state)) {
            return "Dossier en cours d'examen. Facultatif pour publier : le badge s'affiche une fois le dossier approuvé.";
        }
        if (VerificationService.CHANGES_REQUESTED.equals(state)) {
            return "Des corrections sont demandées sur votre dossier. Facultatif pour publier : le badge s'affiche une fois le dossier approuvé.";
        }
        if (VerificationService.REJECTED.equals(state)) {
            return "Dossier refusé. Vous pouvez corriger et soumettre à nouveau ; la publication reste possible sans badge.";
        }
        return "Demandez la vérification (preuve d'existence de l'entreprise et autorisation de représenter). Facultatif pour publier ; le badge « Entreprise vérifiée » s'affiche après validation.";
    }

    private Map<String, Object> expert(User user) {
        Trainer trainer = trainerRepository.findByUser_Id(user.getId()).orElse(null);
        boolean profileDone = trainer != null
                && trainer.getFullName() != null && !trainer.getFullName().isBlank()
                && trainer.getBio() != null && trainer.getBio().trim().length() >= 40
                && trainer.getDomains() != null && !trainer.getDomains().isBlank()
                && trainer.getDeliveryMethods() != null && !trainer.getDeliveryMethods().isBlank();
        boolean commitmentDone = trainer != null && trainer.isCommitmentAccepted();
        String caseStatus = verificationService.expertCaseStatus(user);
        int approvedSpecialties = trainer != null && trainer.getId() != null
                ? verificationService.approvedSpecialtyCodes(trainer.getId()).size() : 0;
        boolean visible = trainer != null
                && verificationService.isExpertPubliclyVisible(trainer)
                && trainer.isVisibleToCandidates();
        boolean submitted = caseStatus != null
                && !VerificationService.NOT_STARTED.equals(caseStatus)
                && !VerificationService.DRAFT.equals(caseStatus)
                && !VerificationService.REJECTED.equals(caseStatus);
        boolean suspended = VerificationService.SUSPENDED.equals(caseStatus);

        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("account", "Compte créé",
                "E-mail vérifié et mot de passe défini.", true, false, null, null));
        steps.add(step("profile", "Profil professionnel complété",
                "Nom, présentation (au moins 40 caractères), domaines et modalités d'accompagnement.",
                profileDone, false, "Compléter mon profil", "trainer.html"));
        steps.add(step("commitment", "Engagement expert accepté",
                "Ne pas annuler une séance réservée, être payé à la fin du pack.",
                commitmentDone, false, "Lire et accepter l'engagement", "trainer.html"));
        steps.add(step("case", "Dossier de vérification déposé",
                expertCaseText(caseStatus, submitted),
                submitted, false, "Ouvrir mon dossier", "verification.html"));
        steps.add(step("approval", "Dossier et spécialité approuvés",
                visible
                        ? "Votre profil est visible dans les suggestions et les candidats peuvent réserver."
                        : "Vous accédez à votre espace, mais vous n'apparaissez pas dans les suggestions et les candidats ne peuvent pas réserver tant que le dossier et au moins une spécialité ne sont pas approuvés (avec un profil complet et l'engagement accepté).",
                visible, false, "Voir mon dossier", "verification.html"));

        Map<String, Object> banner = null;
        if (!visible) {
            String headline;
            String tone;
            if (suspended) {
                tone = "danger";
                headline = "Vérification experte suspendue";
            } else if (VerificationService.REJECTED.equals(caseStatus)) {
                tone = "danger";
                headline = "Dossier expert refusé";
            } else if (!profileDone) {
                tone = "warning";
                headline = "Complétez votre profil expert pour être approuvé";
            } else if (!commitmentDone) {
                tone = "warning";
                headline = "Acceptez l'engagement expert pour continuer";
            } else if (VerificationService.PENDING.equals(caseStatus)) {
                tone = "info";
                headline = "Votre dossier expert est en cours d'examen";
            } else if (VerificationService.CHANGES_REQUESTED.equals(caseStatus)) {
                tone = "warning";
                headline = "Des corrections sont demandées sur votre dossier expert";
            } else {
                tone = "info";
                headline = "Faites valider votre profil expert";
            }
            String message;
            if (suspended) {
                message = "Votre profil n'est pas visible dans les suggestions et n'est pas réservable. Contactez le support pour faire réexaminer votre dossier.";
            } else if (VerificationService.REJECTED.equals(caseStatus)) {
                message = "Corrigez votre dossier puis soumettez-le à nouveau. Vous n'apparaissez pas dans les suggestions et les candidats ne peuvent pas réserver tant que le dossier et au moins une spécialité ne sont pas approuvés.";
            } else {
                message = "Vous accédez à votre espace, mais vous n'apparaissez pas dans les suggestions et les candidats ne peuvent pas réserver tant que votre profil professionnel, votre engagement, votre dossier et au moins une spécialité ne sont pas validés.";
            }
            banner = banner(tone, headline, message, "Voir mon parcours", "parcours.html");
        }
        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("profileComplete", profileDone);
        flags.put("commitmentAccepted", commitmentDone);
        flags.put("caseStatus", caseStatus);
        flags.put("approvedSpecialties", approvedSpecialties);
        flags.put("visibleToCandidates", visible);
        flags.put("suspended", suspended);
        return result("FORMATEUR", banner != null, visible, banner,
                "Parcours expert",
                "Votre espace est accessible immédiatement ; la visibilité dans les suggestions et la réservation viennent après validation.",
                steps, flags);
    }

    private static String expertCaseText(String caseStatus, boolean submitted) {
        if (caseStatus == null || VerificationService.NOT_STARTED.equals(caseStatus)
                || VerificationService.DRAFT.equals(caseStatus)) {
            return "Déposez vos justificatifs (identité et compétence) et demandez au moins une spécialité.";
        }
        if (VerificationService.PENDING.equals(caseStatus)) {
            return "Dossier en cours d'examen par l'équipe HireLink.";
        }
        if (VerificationService.CHANGES_REQUESTED.equals(caseStatus)) {
            return "Des corrections sont demandées : mettez le dossier à jour puis soumettez-le à nouveau.";
        }
        if (VerificationService.REJECTED.equals(caseStatus)) {
            return "Dossier refusé : corrigez-le puis soumettez-le à nouveau.";
        }
        if (VerificationService.SUSPENDED.equals(caseStatus)) {
            return "Dossier suspendu : contactez le support pour le faire réexaminer.";
        }
        if (VerificationService.APPROVED.equals(caseStatus)) {
            return "Dossier approuvé par l'équipe HireLink.";
        }
        return submitted ? "Dossier déposé." : "Dossier à compléter.";
    }

    private Map<String, Object> admin(User user) {
        return result("ADMINISTRATEUR", false, true, null,
                "Parcours administrateur",
                "Accès complet à l'administration HireLink.",
                List.of(), Map.of());
    }

    private static Map<String, Object> step(String key, String title, String description,
                                            boolean done, boolean optional,
                                            String actionLabel, String actionHref) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("key", key);
        s.put("title", title);
        s.put("description", description);
        s.put("done", done);
        s.put("optional", optional);
        s.put("actionLabel", actionLabel);
        s.put("actionHref", actionHref);
        return s;
    }

    private static Map<String, Object> banner(String tone, String headline, String message,
                                              String ctaLabel, String ctaHref) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("tone", tone);
        b.put("headline", headline);
        b.put("message", message);
        b.put("ctaLabel", ctaLabel);
        b.put("ctaHref", ctaHref);
        return b;
    }

    private static Map<String, Object> result(String role, boolean showBanner, boolean complete,
                                              Map<String, Object> banner, String title, String subtitle,
                                              List<Map<String, Object>> steps, Map<String, Object> flags) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", role);
        out.put("showBanner", showBanner);
        out.put("complete", complete);
        out.put("banner", banner);
        out.put("title", title);
        out.put("subtitle", subtitle);
        out.put("steps", steps);
        out.put("flags", flags);
        return out;
    }
}
