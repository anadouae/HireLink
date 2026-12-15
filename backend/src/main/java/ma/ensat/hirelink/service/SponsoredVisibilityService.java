package ma.ensat.hirelink.service;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * HireLink Pro — visibilité sponsorisée.
 * <ul>
 *   <li>{@value PlanSettings#SPONSORED_VIEWS_PER_MONTH} vues sponsorisées par mois et par entreprise ;</li>
 *   <li>aucun plafond d'offres boostées en même temps : chaque offre a son interrupteur ;</li>
 *   <li>une vue = une offre affichée « mise en avant » dans une page de résultats candidat ;</li>
 *   <li>stock épuisé = l'offre reprend sa place normale, sans badge ;</li>
 *   <li>seules les offres déjà pertinentes pour la recherche remontent, sans plafond par page ;
 *       le score de compatibilité n'est jamais modifié.</li>
 * </ul>
 */
@Service
public class SponsoredVisibilityService {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    private final JobOfferRepository offers;
    private final OrganizationRepository organizations;
    private final OrganizationService organizationService;

    public SponsoredVisibilityService(JobOfferRepository offers, OrganizationRepository organizations,
                                      OrganizationService organizationService) {
        this.offers = offers;
        this.organizations = organizations;
        this.organizationService = organizationService;
    }

    public static String currentPeriod() {
        return YearMonth.now(ZONE).toString();
    }

    public static int usedThisMonth(Organization org) {
        if (org == null) return 0;
        return currentPeriod().equals(org.getSponsoredViewsPeriod()) ? Math.max(0, org.getSponsoredViewsUsed()) : 0;
    }

    public static int remaining(Organization org) {
        if (!PlanSettings.isProOrg(org)) return 0;
        return Math.max(0, PlanSettings.SPONSORED_VIEWS_PER_MONTH - usedThisMonth(org));
    }

    /** Offre réellement mise en avant maintenant : interrupteur + Pro actif + stock + offre ouverte. */
    public static boolean isEffectivelyBoosted(JobOffer o) {
        return o != null && o.isBoosted() && o.isPublished() && !o.isSuspended()
                && o.getClosedAt() == null && o.getArchivedAt() == null
                && remaining(o.getOrganization()) > 0;
    }

    /** Stock affiché au recruteur. */
    @Transactional(readOnly = true)
    public Map<String, Object> stock(User recruiter) {
        Organization org = organizationService.currentOrganization(recruiter);
        Map<String, Object> out = new LinkedHashMap<>();
        boolean pro = PlanSettings.isProOrg(org);
        out.put("pro", pro);
        out.put("monthlyAllowance", pro ? PlanSettings.SPONSORED_VIEWS_PER_MONTH : 0);
        out.put("used", usedThisMonth(org));
        out.put("remaining", remaining(org));
        out.put("period", currentPeriod());
        long boostedOffers = org == null ? 0 : offers.findByOrganizationId(org.getId()).stream()
                .filter(JobOffer::isBoosted).count();
        out.put("boostedOffers", boostedOffers);
        if (!pro) out.put("message", "La mise en avant des offres est incluse dans " + PlanSettings.RECRUITER_PRO_LABEL + ".");
        return out;
    }

    /** Interrupteur par offre. Activer exige HireLink Pro et du stock ; désactiver est toujours possible. */
    @Transactional
    public Map<String, Object> setBoost(User recruiter, Long offerId, boolean on) {
        JobOffer o = offers.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre introuvable"));
        if (recruiter == null || recruiter.getRole() == Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Pas propriétaire");
        }
        organizationService.assertCanTreatOffer(recruiter, o);
        Organization org = o.getOrganization();
        if (on) {
            if (!PlanSettings.isProOrg(org)) {
                throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                        "La mise en avant est incluse dans " + PlanSettings.RECRUITER_PRO_LABEL + ".");
            }
            if (remaining(org) <= 0) {
                throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                        "Vos " + PlanSettings.SPONSORED_VIEWS_PER_MONTH
                                + " vues sponsorisées du mois sont utilisées. Le stock repart le 1er du mois.");
            }
        }
        o.setBoosted(on);
        offers.save(o);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("offerId", o.getId());
        out.put("boosted", o.isBoosted());
        out.put("effective", isEffectivelyBoosted(o));
        out.put("remaining", remaining(org));
        return out;
    }

    /**
     * Réordonne une liste DÉJÀ classée par pertinence : sur chaque page, les offres mises en avant (dans
     * l'ordre de pertinence) occupent les premières places, au plus {@code maxPerPage}. Les autres gardent
     * leur ordre. Aucune offre n'est ajoutée ni retirée : la liste ne contient que des résultats pertinents.
     */
    public static <T> List<T> pinBoosted(List<T> ranked, Set<Integer> boostedIdx, int pageSize, int maxPerPage) {
        if (ranked == null || ranked.isEmpty() || boostedIdx == null || boostedIdx.isEmpty() || maxPerPage <= 0) {
            return ranked;
        }
        List<T> boosted = new ArrayList<>();
        List<T> normal = new ArrayList<>();
        for (int i = 0; i < ranked.size(); i++) {
            if (boostedIdx.contains(i)) boosted.add(ranked.get(i)); else normal.add(ranked.get(i));
        }
        int size = Math.max(1, pageSize);
        int cap = Math.min(maxPerPage, size);
        List<T> out = new ArrayList<>(ranked.size());
        int b = 0, n = 0;
        while (b < boosted.size() || n < normal.size()) {
            int slots = size;
            for (int k = 0; k < cap && b < boosted.size() && slots > 0; k++, slots--) out.add(boosted.get(b++));
            for (; slots > 0 && n < normal.size(); slots--) out.add(normal.get(n++));
            // Plus d'offres normales : le reste des offres boostées suit, toujours par page plafonnée.
            if (n >= normal.size()) {
                for (; slots > 0 && b < boosted.size(); slots--) out.add(boosted.get(b++));
            }
        }
        return out;
    }

    /** Offres internes candidates à la mise en avant, par identifiant d'offre. */
    @Transactional(readOnly = true)
    public Set<Long> boostedOfferIds(Collection<Long> offerIds) {
        if (offerIds == null || offerIds.isEmpty()) return Set.of();
        Set<Long> flagged = new java.util.HashSet<>(offers.findBoostedOpenIds());
        List<Long> wanted = offerIds.stream().filter(flagged::contains).distinct().toList();
        if (wanted.isEmpty()) return Set.of();
        Set<Long> out = new java.util.HashSet<>();
        for (JobOffer o : offers.findAllById(wanted)) {
            if (isEffectivelyBoosted(o)) out.add(o.getId());
        }
        return out;
    }

    /**
     * Décompte des vues pour les offres affichées « mises en avant » sur la page servie. Chaque entreprise est
     * débitée atomiquement ; si son stock ne couvre pas toutes ses offres affichées, seules les premières
     * gardent le badge. Retourne l'ensemble des offres effectivement facturées (badge à afficher).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Set<Long> chargeImpressions(List<Long> shownBoostedOfferIds) {
        if (shownBoostedOfferIds == null || shownBoostedOfferIds.isEmpty()) return Set.of();
        Map<Long, List<Long>> byOrg = new LinkedHashMap<>();
        Map<Long, JobOffer> cache = new HashMap<>();
        for (JobOffer o : offers.findAllById(shownBoostedOfferIds)) cache.put(o.getId(), o);
        for (Long id : shownBoostedOfferIds) {
            JobOffer o = cache.get(id);
            if (o == null || o.getOrganization() == null) continue;
            byOrg.computeIfAbsent(o.getOrganization().getId(), k -> new ArrayList<>()).add(id);
        }
        Set<Long> charged = new java.util.LinkedHashSet<>();
        String period = currentPeriod();
        for (Map.Entry<Long, List<Long>> e : byOrg.entrySet()) {
            List<Long> ids = e.getValue();
            for (Long id : ids) {
                if (organizations.consumeSponsoredViews(e.getKey(), period, 1, PlanSettings.SPONSORED_VIEWS_PER_MONTH) == 1) {
                    offers.addSponsoredImpressions(id, 1);
                    charged.add(id);
                } else {
                    break; // stock épuisé : les suivantes retombent au classement normal, sans badge
                }
            }
        }
        return charged;
    }

    /** Aide au classement : index des éléments d'une liste dont l'offre est mise en avant. */
    public <T> Set<Integer> boostedIndexes(List<T> ranked, Function<T, Long> internalOfferIdOf) {
        List<Long> ids = new ArrayList<>();
        for (T t : ranked) {
            Long id = internalOfferIdOf.apply(t);
            if (id != null) ids.add(id);
        }
        Set<Long> boosted = boostedOfferIds(ids);
        Set<Integer> idx = new java.util.HashSet<>();
        if (boosted.isEmpty()) return idx;
        for (int i = 0; i < ranked.size(); i++) {
            Long id = internalOfferIdOf.apply(ranked.get(i));
            if (id != null && boosted.contains(id)) idx.add(i);
        }
        return idx;
    }
}
