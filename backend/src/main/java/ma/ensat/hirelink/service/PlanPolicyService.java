package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Quotas serveur Vague 2 : sièges, offres actives, résolution de formule. */
@Service
public class PlanPolicyService {

    private final OrganizationRepository organizations;
    private final MembershipRepository memberships;
    private final JobOfferRepository offers;

    public PlanPolicyService(OrganizationRepository organizations,
                             MembershipRepository memberships,
                             JobOfferRepository offers) {
        this.organizations = organizations;
        this.memberships = memberships;
        this.offers = offers;
    }

    public PlanTier resolveOrgTier(Organization org) {
        if (org == null) return PlanTier.ESSENTIEL;
        return PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR);
    }

    public PlanTier resolveUserTier(User user) {
        if (user == null) return PlanTier.GRATUIT;
        if (user.getRole() == Role.RECRUTEUR && user.getAssignedOrgId() != null) {
            Organization org = organizations.findById(user.getAssignedOrgId()).orElse(null);
            if (org != null) return resolveOrgTier(org);
        }
        return PlanTier.normalize(user.getPlanTier(), user.getRole() == null ? Role.CANDIDAT : user.getRole());
    }

    public void assertCanInviteSeat(Organization org) {
        PlanTier tier = resolveOrgTier(org);
        int max = tier.seatLimit();
        long seats = memberships.countTeamSeats(org.getId());
        if (seats >= max) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Capacité d’équipe atteinte (" + seats + "/" + max + " sièges sur "
                            + tier.displayLabel() + "). Les membres existants sont conservés ; "
                            + "passez à une formule supérieure pour inviter de nouveaux collègues.");
        }
    }

    public void assertCanPublishOffer(User recruiter, Organization org, Long excludeOfferId) {
        if (recruiter != null && recruiter.getRole() == Role.ADMINISTRATEUR) return;
        if (org == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Publiez depuis un espace entreprise pour appliquer les quotas d’offres.");
        }
        PlanTier tier = resolveOrgTier(org);
        int max = tier.activeOfferLimit();
        long active = excludeOfferId == null
                ? offers.countActiveByOrganizationId(org.getId())
                : offers.countActiveByOrganizationIdExcluding(org.getId(), excludeOfferId);
        if (active >= max) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Garde-fou technique atteint (" + max + " offres actives). Dépubliez une offre pour en publier une autre. "
                            + "Les candidatures déjà reçues ne sont pas limitées.");
        }
        int monthly = tier.monthlyPublishLimit();
        if (monthly < 0) return;
        // Une offre déjà publiée une fois (republication, réouverture) ne recompte pas dans le mois.
        if (excludeOfferId != null && offers.findById(excludeOfferId)
                .map(o -> o.getFirstPublishedAt() != null).orElse(false)) {
            return;
        }
        long published = offers.countFirstPublishedSince(org.getId(), startOfMonth());
        if (published >= monthly) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Vous avez publié " + published + " offres ce mois-ci, le maximum de la formule "
                            + tier.displayLabel() + ". Le compteur repart le 1er du mois ; avec "
                            + ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL
                            + ", vos publications sont illimitées. Les candidatures reçues ne sont jamais limitées.");
        }
    }

    /** Début du mois civil à Casablanca (le quota mensuel suit le calendrier de l'utilisateur). */
    static java.time.Instant startOfMonth() {
        java.time.ZoneId zone = java.time.ZoneId.of("Africa/Casablanca");
        return java.time.YearMonth.now(zone).atDay(1).atStartOfDay(zone).toInstant();
    }

    public Map<String, Object> quotaSnapshot(Organization org) {
        PlanTier tier = resolveOrgTier(org);
        long seats = memberships.countTeamSeats(org.getId());
        long active = offers.countActiveByOrganizationId(org.getId());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("plan", tier.name());
        row.put("planLabel", tier.displayLabel());
        row.put("seatsUsed", seats);
        row.put("seatsLimit", tier.seatLimit());
        row.put("seatsRemaining", Math.max(0, tier.seatLimit() - seats));
        row.put("seatsOverLimit", seats > tier.seatLimit());
        row.put("activeOffers", active);
        row.put("activeOfferLimit", tier.activeOfferLimit());
        row.put("offersUnlimited", tier.unlimitedOffers());
        row.put("monthlyPublishLimit", tier.monthlyPublishLimit());
        row.put("offersPublishedThisMonth", offers.countFirstPublishedSince(org.getId(), startOfMonth()));
        row.put("receivedApplicationsUnlimited", true);
        return row;
    }
}
