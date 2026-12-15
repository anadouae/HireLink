package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.CommercialPlan;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.CommercialPlanRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class BillingCatalogService {

    private final CommercialPlanRepository planRepository;
    private final BillingInvoiceRepository invoiceRepository;
    private final ma.ensat.hirelink.repository.OrganizationRepository organizationRepository;
    private final ma.ensat.hirelink.repository.UserRepository userRepository;

    @Value("${hirelink.billing.vat-rate:}")
    private String vatRate;

    public BillingCatalogService(CommercialPlanRepository planRepository,
                                 BillingInvoiceRepository invoiceRepository,
                                 ma.ensat.hirelink.repository.OrganizationRepository organizationRepository,
                                 ma.ensat.hirelink.repository.UserRepository userRepository) {
        this.planRepository = planRepository;
        this.invoiceRepository = invoiceRepository;
        this.organizationRepository = organizationRepository;
        this.userRepository = userRepository;
    }

    /** Anciennes formules : gardées en base pour l'historique des factures, jamais proposées ni affichées. */
    public static final Set<String> RETIRED_CODES = Set.of("ACCES", "PREMIUM", "ENTREPRISE");

    @Transactional
    public List<CommercialPlan> plans() {
        return planRepository.findAll();
    }

    /** Formules proposées aujourd'hui (sans les anciennes), dans l'ordre du catalogue. */
    @Transactional
    public List<CommercialPlan> catalog() {
        List<String> order = List.of("ESSENTIEL", "PROFESSIONNEL", "GRATUIT", "PERFORMANCE");
        return planRepository.findAll().stream()
                .filter(p -> p.getCode() != null && !RETIRED_CODES.contains(p.getCode().trim().toUpperCase()))
                .sorted(java.util.Comparator.comparingInt(p -> {
                    int i = order.indexOf(p.getCode().trim().toUpperCase());
                    return i < 0 ? order.size() : i;
                }))
                .toList();
    }

    @Transactional
    public CommercialPlan update(String code, Map<String, Object> body) {
        CommercialPlan plan = planRepository.findByCode(code.trim().toUpperCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Plan introuvable"));
        if (body.get("label") != null && !String.valueOf(body.get("label")).isBlank()) {
            plan.setLabel(String.valueOf(body.get("label")).trim());
        }
        if (body.get("features") != null) {
            plan.setFeatures(String.valueOf(body.get("features")).trim());
        }
        if (body.get("credits") != null) {
            plan.setCredits(Math.max(0, Integer.parseInt(String.valueOf(body.get("credits")))));
        }
        if (body.get("monthlyMad") != null) {
            plan.setMonthlyMad(Math.max(0, Integer.parseInt(String.valueOf(body.get("monthlyMad")))));
        }
        if (body.get("yearlyMad") != null) {
            plan.setYearlyMad(Math.max(0, Integer.parseInt(String.valueOf(body.get("yearlyMad")))));
        } else if (body.get("monthlyMad") != null) {
            plan.setYearlyMad(plan.getMonthlyMad() * 10);
        }
        return planRepository.save(plan);
    }

    public CommercialPlan require(PlanTier tier) {
        return planRepository.findByCode(tier.name())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Plan introuvable"));
    }

    /**
     * Devis sans écriture : montants calculés côté serveur à partir du catalogue et du taux TVA configuré.
     * Ne crée pas de facture. Le navigateur n'invente ni prix ni TVA.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> quote(PlanTier tier, String cycle) {
        CommercialPlan plan = require(tier);
        String period = "year".equalsIgnoreCase(cycle) ? "year" : "month";
        int ttc = "year".equals(period) ? plan.getYearlyMad() : plan.getMonthlyMad();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("plan", plan.getCode());
        row.put("planLabel", plan.getLabel());
        row.put("audience", plan.getAudience());
        row.put("cycle", period);
        row.put("cycleLabel", "year".equals(period) ? "Annuel" : "Mensuel");
        row.put("currency", "MAD");
        row.put("features", plan.getFeatures() == null ? "" : plan.getFeatures());
        row.put("credits", plan.getCredits());
        row.put("payable", ttc > 0);
        if (ttc <= 0) {
            row.put("amountHt", 0);
            row.put("tva", 0);
            row.put("amountTtc", 0);
            row.put("vatConfigured", vatRate != null && !vatRate.isBlank());
            row.put("message", "Formule gratuite : aucun paiement.");
            return row;
        }
        Amounts amounts = amounts(ttc);
        row.put("amountHt", amounts.ht());
        row.put("tva", amounts.tva());
        row.put("amountTtc", ttc);
        row.put("vatConfigured", amounts.configured());
        row.put("vatRateConfigured", vatRate == null ? "" : vatRate);
        row.put("vatHypothesisNote",
                "Le taux configuré (ex. 0,20) est une hypothèse technique ; son applicabilité juridique n’est pas confirmée.");
        row.put("paymentMode", "CARD");
        if (!amounts.configured()) {
            row.put("message", "TVA non configurée sur le serveur : le total TTC du catalogue est affiché ; le détail HT/TVA reste non ventilé.");
        }
        return row;
    }

    /** Recalcule HT/TVA à partir d’un TTC déjà réduit (promotion). */
    public Map<String, Object> quoteAmountsFromTtc(int ttc) {
        Amounts amounts = amounts(Math.max(0, ttc));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("amountHt", amounts.ht());
        row.put("tva", amounts.tva());
        row.put("amountTtc", Math.max(0, ttc));
        row.put("vatConfigured", amounts.configured());
        return row;
    }

    private static final Set<String> OPEN = Set.of("NON_PAYEE", "EMISE");

    /**
     * Facture d'un abonnement payant, non réglée. Les droits ne sont pas accordés ici.
     * Une facture ouverte identique est réutilisée pour éviter les doublons.
     */
    @Transactional
    public BillingInvoice issuePending(Organization org, ma.ensat.hirelink.model.User debtor, PlanTier tier, String cycle) {
        return issuePending(org, debtor, tier, cycle, null, -1);
    }

    /**
     * @param promoNote libellé promo éventuel (historique)
     * @param forcedTtc TTC déjà réduit (&lt; 0 = prix catalogue)
     */
    @Transactional
    public BillingInvoice issuePending(Organization org, ma.ensat.hirelink.model.User debtor, PlanTier tier,
                                       String cycle, String promoNote, int forcedTtc) {
        CommercialPlan plan = require(tier);
        String period = "year".equalsIgnoreCase(cycle) ? "year" : "month";
        int listTtc = "year".equals(period) ? plan.getYearlyMad() : plan.getMonthlyMad();
        if (listTtc <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette formule est gratuite : elle ne produit pas de facture.");
        }
        int ttc = forcedTtc >= 0 ? forcedTtc : listTtc;
        if (ttc < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Montant TTC invalide.");
        }
        BillingInvoice open = findOpen(org, debtor, plan.getCode(), period);
        if (open != null && forcedTtc < 0) return open;
        Amounts amounts = amounts(ttc);
        BillingInvoice invoice = new BillingInvoice();
        invoice.setNumber(org != null ? nextNumber(org.getId()) : nextUserNumber(debtor.getId()));
        invoice.setOrganization(org);
        invoice.setDebtorUser(debtor);
        invoice.setPlanCode(plan.getCode());
        invoice.setPlanLabel(plan.getLabel());
        invoice.setCycle(period);
        invoice.setAmountHt(amounts.ht());
        invoice.setTva(amounts.tva());
        invoice.setAmountTtc(ttc);
        invoice.setVatConfigured(amounts.configured());
        invoice.setStatus("NON_PAYEE");
        invoice.setRightsApplied(false);
        invoice.setIssuedAt(Instant.now());
        String note = "";
        if (promoNote != null && !promoNote.isBlank()) {
            note = "Promotion : " + promoNote.trim();
            if (forcedTtc >= 0 && forcedTtc != listTtc) {
                note += " · catalogue " + listTtc + " MAD TTC → " + ttc + " MAD TTC";
            }
        }
        note = (note + " · Prix TTC (TVA selon la configuration)").trim();
        if (note.startsWith("·")) note = note.substring(1).trim();
        invoice.setNote(note);
        if (org != null) {
            invoice.setBillToName(org.getName());
            invoice.setBillToEmail(debtor.getEmail());
            invoice.setBillToExtra(org.getIce() == null || org.getIce().isBlank() ? "" : "ICE " + org.getIce());
        } else {
            invoice.setBillToName(debtor.getFullName());
            invoice.setBillToEmail(debtor.getEmail());
            invoice.setBillToExtra("");
        }
        return invoiceRepository.save(invoice);
    }

    /** Facture payée d'un pack ponctuel (prestation unique, distincte des abonnements). */
    @Transactional
    public BillingInvoice issuePackInvoice(ma.ensat.hirelink.model.User debtor, String packCode, String packLabel,
                                           int ttc, String transactionRef, String note) {
        Amounts amounts = amounts(ttc);
        BillingInvoice invoice = new BillingInvoice();
        invoice.setNumber(nextUserNumber(debtor.getId()));
        invoice.setDebtorUser(debtor);
        invoice.setPlanCode(("PACK_" + packCode).length() > 32 ? ("PACK_" + packCode).substring(0, 32) : "PACK_" + packCode);
        invoice.setPlanLabel(packLabel.length() > 80 ? packLabel.substring(0, 80) : packLabel);
        invoice.setCycle("once");
        invoice.setAmountHt(amounts.ht());
        invoice.setTva(amounts.tva());
        invoice.setAmountTtc(ttc);
        invoice.setVatConfigured(amounts.configured());
        invoice.setStatus("PAYEE");
        invoice.setRightsApplied(true);
        invoice.setIssuedAt(Instant.now());
        invoice.setPaidAt(Instant.now());
        invoice.setTransactionRef(transactionRef);
        invoice.setNote(note == null ? "Pack ponctuel · Prix TTC" : (note.length() > 255 ? note.substring(0, 255) : note));
        invoice.setBillToName(debtor.getFullName());
        invoice.setBillToEmail(debtor.getEmail());
        invoice.setBillToExtra("");
        return invoiceRepository.save(invoice);
    }

    private BillingInvoice findOpen(Organization org, ma.ensat.hirelink.model.User debtor, String plan, String period) {
        List<BillingInvoice> rows = org != null
                ? invoiceRepository.findByOrganizationIdAndStatusInOrderByIssuedAtDesc(org.getId(), OPEN)
                : invoiceRepository.findByDebtorUserIdAndOrganizationIsNullAndStatusInOrderByIssuedAtDesc(debtor.getId(), OPEN);
        for (BillingInvoice row : rows) {
            if (plan.equals(row.getPlanCode()) && period.equals(row.getCycle()) && row.payable()) return row;
        }
        return null;
    }

    private Amounts amounts(int ttc) {
        if (vatRate == null || vatRate.isBlank()) {
            return new Amounts(ttc, 0, false);
        }
        double rate;
        try {
            rate = Double.parseDouble(vatRate.trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Taux de TVA illisible.");
        }
        if (rate < 0 || rate > 1) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Taux de TVA hors limites.");
        }
        double ht = Math.round((ttc / (1 + rate)) * 100.0) / 100.0;
        double tva = Math.round((ttc - ht) * 100.0) / 100.0;
        return new Amounts(ht, tva, true);
    }

    private record Amounts(double ht, double tva, boolean configured) {}

    @Transactional(readOnly = true)
    public List<BillingInvoice> invoices() {
        return invoiceRepository.findAllByOrderByIssuedAtDesc();
    }

    /** Les documents historiques restent lisibles. Cette version ne crée plus d'avoir et ne change pas un statut à la main. */

    /**
     * La ligne se lit dans une session ouverte : après une écriture, l'entité rendue par save() est
     * détachée et son entreprise reste un proxy non initialisé. On la relit plutôt que de la toucher à l'aveugle.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> toInvoice(BillingInvoice maybeDetached) {
        BillingInvoice invoice = invoiceRepository.findById(maybeDetached.getId()).orElse(maybeDetached);
        Organization org = invoice.getOrganization();
        ma.ensat.hirelink.model.User debtor = invoice.getDebtorUser();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", invoice.getId());
        row.put("number", invoice.getNumber());
        row.put("issuedAt", invoice.getIssuedAt().toString());
        row.put("organization", org == null ? "" : org.getName());
        row.put("organizationId", org == null ? null : org.getId());
        row.put("ice", org == null || org.getIce() == null ? "" : org.getIce());
        row.put("debtorUserId", debtor == null ? null : debtor.getId());
        row.put("debtorName", invoice.getBillToName() == null ? (debtor == null ? "" : debtor.getFullName()) : invoice.getBillToName());
        row.put("debtorEmail", invoice.getBillToEmail() == null ? (debtor == null ? "" : debtor.getEmail()) : invoice.getBillToEmail());
        row.put("plan", invoice.getPlanCode());
        row.put("planLabel", invoice.getPlanLabel());
        row.put("cycle", invoice.getCycle());
        row.put("amountHt", invoice.getAmountHt());
        row.put("tva", invoice.getTva());
        row.put("amountTtc", invoice.getAmountTtc());
        row.put("currency", "MAD");
        row.put("status", invoice.canonicalStatus());
        row.put("storedStatus", invoice.getStatus());
        row.put("vatConfigured", invoice.getVatConfigured());
        row.put("payable", invoice.payable());
        row.put("paidAt", invoice.getPaidAt() == null ? "" : invoice.getPaidAt().toString());
        row.put("transactionRef", invoice.getTransactionRef() == null ? "" : invoice.getTransactionRef());
        row.put("note", invoice.getNote() == null ? "" : invoice.getNote());
        row.put("cancels", invoice.getCancelsInvoiceId() == null ? ""
                : invoiceRepository.findById(invoice.getCancelsInvoiceId()).map(BillingInvoice::getNumber).orElse(""));
        return row;
    }

    /**
     * Numérotation métier : une séquence par entreprise et par mois (HL-AAAAMM-entreprise-n).
     * L'ancien « count() global + 1 » attribuait le même numéro à deux entreprises et échouait sur
     * l'index unique de billing_invoices.number. Le verrou de ligne sur l'entreprise sérialise deux
     * facturations simultanées ; la contrainte d'unicité reste le filet.
     */
    private String nextNumber(Long orgId) {
        organizationRepository.findByIdForUpdate(orgId);
        String month = DateTimeFormatter.ofPattern("yyyyMM").withZone(ZoneId.of("Africa/Casablanca")).format(Instant.now());
        String prefix = "HL-" + month + "-" + orgId + "-";
        long alreadyIssued = invoiceRepository.countByOrganizationIdAndNumberStartingWith(orgId, prefix);
        return prefix + (alreadyIssued + 1);
    }

    private String nextUserNumber(Long userId) {
        userRepository.findByIdForUpdate(userId);
        String month = DateTimeFormatter.ofPattern("yyyyMM").withZone(ZoneId.of("Africa/Casablanca")).format(Instant.now());
        String prefix = "HL-" + month + "-U" + userId + "-";
        long alreadyIssued = invoiceRepository.countByDebtorUserIdAndNumberStartingWith(userId, prefix);
        return prefix + (alreadyIssued + 1);
    }

    /**
     * Filet de sécurité si la vérification du catalogue n’a pas encore tourné :
     * catalogue minimal. La source de vérité à jour est PlanCatalogMigrationService.
     */
    /**
     * Catalogue commercial minimal : crée chaque formule manquante (tests create-drop, ISO sans migration,
     * ou base vidée après une suite Maven). Ne remplace pas {@link PlanCatalogMigrationService}.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void ensureDefaults() {
        // Valeurs : config.PlanSettings (formules validées le 30/11/2026).
        seedIfMissing("ESSENTIEL", ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_LABEL, "RECRUTEUR", 0, 0,
                ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_MONTHLY_AI_CREDITS, PlanCatalogMigrationService.ESSENTIEL_FEATURES);
        seedIfMissing("PROFESSIONNEL", ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL, "RECRUTEUR",
                ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_MAD, ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_YEARLY_MAD,
                ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_BONUS_AI_CREDITS, PlanCatalogMigrationService.PROFESSIONNEL_FEATURES);
        // Ancien code conservé pour l'historique (les factures existantes le référencent), jamais proposé.
        seedIfMissing("ENTREPRISE", ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL, "RECRUTEUR", 0, 0,
                ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_BONUS_AI_CREDITS, PlanCatalogMigrationService.ENTREPRISE_FEATURES);
        seedIfMissing("GRATUIT", ma.ensat.hirelink.config.PlanSettings.CANDIDATE_FREE_LABEL, "CANDIDAT", 0, 0,
                ma.ensat.hirelink.config.PlanSettings.CANDIDATE_FREE_AI_CREDITS, PlanCatalogMigrationService.GRATUIT_FEATURES);
        seedIfMissing("PERFORMANCE", ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_LABEL, "CANDIDAT",
                ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_MONTHLY_MAD, ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_YEARLY_MAD,
                ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_MONTHLY_AI_CREDITS, PlanCatalogMigrationService.PERFORMANCE_FEATURES);
    }

    private void seedIfMissing(String code, String label, String audience, int month, int year, int credits, String features) {
        if (planRepository.findByCode(code).isPresent()) return;
        CommercialPlan plan = new CommercialPlan();
        plan.setCode(code);
        plan.setLabel(label);
        plan.setAudience(audience);
        plan.setMonthlyMad(month);
        plan.setYearlyMad(year);
        plan.setCredits(credits);
        plan.setFeatures(features);
        planRepository.save(plan);
    }

    public Map<String, Object> toPlan(CommercialPlan plan) {
        Map<String, Object> row = toPlanBase(plan);
        try {
            PlanTier tier = PlanTier.valueOf(plan.getCode());
            row.put("seats", tier.isRecruiterPlan() ? tier.seatLimit() : null);
            row.put("activeOffers", tier.isRecruiterPlan() ? tier.activeOfferLimit() : null);
            row.put("offersUnlimited", tier.isRecruiterPlan() && tier.unlimitedOffers());
            row.put("paid", tier.isPaid());
            row.put("displayLabel", tier.displayLabel());
        } catch (Exception ignored) {
            row.put("displayLabel", plan.getLabel());
        }
        row.put("receivedApplicationsUnlimited", true);
        row.put("currency", "MAD");
        row.put("priceIsTtc", true);
        row.put("paymentMode", "CARD");
        return row;
    }

    private Map<String, Object> toPlanBase(CommercialPlan plan) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("code", plan.getCode());
        row.put("label", plan.getLabel());
        row.put("audience", plan.getAudience());
        row.put("monthlyMad", plan.getMonthlyMad());
        row.put("yearlyMad", plan.getYearlyMad());
        row.put("credits", plan.getCredits());
        row.put("features", plan.getFeatures() == null ? "" : plan.getFeatures());
        row.put("detail", plan.getFeatures() == null ? "" : plan.getFeatures().replace("\n", " · "));
        return row;
    }
}
