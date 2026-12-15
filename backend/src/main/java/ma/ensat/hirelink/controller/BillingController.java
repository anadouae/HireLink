package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.CommercialPlan;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.BillingCatalogService;
import ma.ensat.hirelink.service.BillingPromotionService;
import ma.ensat.hirelink.service.PaymentService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Abonnement et factures. Le paiement est simulé : le serveur fixe le montant et n'active
 * une formule payante qu'après une transaction réussie.
 */
@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('CANDIDAT','RECRUTEUR','ADMINISTRATEUR')")
@RestController
@RequestMapping("/api/v1/billing")
@Tag(name = "Facturation et abonnements", description = "Plans, paiement, factures et droits d'abonnement.")
public class BillingController {


    private final BillingCatalogService billingCatalogService;
    private final PaymentService payments;
    private final BillingPromotionService promotions;

    public BillingController(BillingCatalogService billingCatalogService,
                             PaymentService payments,
                             BillingPromotionService promotions) {
        this.billingCatalogService = billingCatalogService;
        this.payments = payments;
        this.promotions = promotions;
    }

    @Operation(summary = "Lister les plans accessibles au compte connecté")
    @GetMapping("/plans")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> plans(@AuthenticationPrincipal User user) {
        String audience = user.getRole() == Role.CANDIDAT ? "CANDIDAT" : "RECRUTEUR";
        List<Map<String, Object>> out = new ArrayList<>();
        for (CommercialPlan plan : billingCatalogService.catalog()) {
            if (user.getRole() == Role.ADMINISTRATEUR || audience.equals(plan.getAudience())) {
                out.add(billingCatalogService.toPlan(plan));
            }
        }
        return out;
    }

    /** Prix publics des formules en vigueur (page d'accueil, visiteurs non connectés). Aucune donnée de compte. */
    @Operation(summary = "Lister les plans et prix publics (visiteurs compris)")
    @GetMapping("/public-plans")
    @org.springframework.security.access.prepost.PreAuthorize("permitAll()")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> publicPlans() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (CommercialPlan plan : billingCatalogService.catalog()) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("code", plan.getCode());
            row.put("label", plan.getLabel());
            row.put("audience", plan.getAudience());
            row.put("monthlyMad", plan.getMonthlyMad());
            row.put("yearlyMad", plan.getYearlyMad());
            out.add(row);
        }
        return out;
    }

    /** Devis catalogue (HT / TVA / TTC) sans créer de facture. */
    @Operation(summary = "Quote")
    @GetMapping("/quote")
    @Transactional(readOnly = true)
    public Map<String, Object> quote(@AuthenticationPrincipal User user,
                                     @RequestParam(defaultValue = "month") String cycle,
                                     @RequestParam(required = false) String plan,
                                     @RequestParam(required = false) String promo) {
        if (promo != null && !promo.isBlank() && plan != null && !plan.isBlank()) {
            return promotions.preview(plan, cycle, promo);
        }
        return payments.quote(user, cycle, plan, promo);
    }

    @Operation(summary = "Subscribe")
    @PostMapping("/subscribe")
    public Map<String, Object> subscribe(@AuthenticationPrincipal User user,
                                         @RequestBody(required = false) Map<String, Object> body) {
        String cycle = body != null && "year".equals(String.valueOf(body.get("cycle"))) ? "year" : "month";
        String plan = body == null || body.get("plan") == null ? null : String.valueOf(body.get("plan"));
        String promo = body == null || body.get("promo") == null ? null : String.valueOf(body.get("promo"));
        return payments.prepare(user, cycle, plan, promo, promotions);
    }

    @Operation(summary = "Abonnement en cours du compte connecté",
            description = "Formule, échéance, résiliation en cours et totaux. Un recruteur lit l'abonnement de son entreprise.")
    @GetMapping("/subscription")
    @Transactional(readOnly = true)
    public Map<String, Object> subscription(@AuthenticationPrincipal User user) {
        return payments.ownSubscription(user);
    }

    @Operation(summary = "Cancel")
    @DeleteMapping("/subscription")
    public Map<String, Object> cancel(@AuthenticationPrincipal User user) {
        return payments.cancel(user);
    }

    @Operation(summary = "Lister les factures", description = "Filtres : période (from/to AAAA-MM-JJ), statut, type (SUBSCRIPTION|PACK), formule ou pack, recherche texte, tri et pagination.")
    @GetMapping("/invoices")
    public Map<String, Object> invoices(@AuthenticationPrincipal User user,
                                        @RequestParam(defaultValue = "mine") String scope,
                                        @RequestParam(required = false) String from,
                                        @RequestParam(required = false) String to,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String type,
                                        @RequestParam(required = false) String plan,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) String sort,
                                        @RequestParam(required = false) String page,
                                        @RequestParam(required = false) String size) {
        return payments.list(user, scope,
                ma.ensat.hirelink.service.InvoiceFilters.of(from, to, status, type, plan, q, sort, page, size, null, null, null));
    }

    @Operation(summary = "Invoice")
    @GetMapping("/invoices/{id}")
    public Map<String, Object> invoice(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return payments.one(user, id);
    }

    @Operation(summary = "Pdf")
    @GetMapping("/invoices/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal User user, @PathVariable Long id) {
        byte[] body = payments.pdf(user, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"facture-" + id + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(body);
    }

    @Operation(summary = "Payer un abonnement")
    @PostMapping("/payments")
    public Map<String, Object> pay(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return payments.pay(user, body);
    }

    @Operation(summary = "Payment")
    @GetMapping("/payments/{id}")
    public Map<String, Object> payment(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return payments.payment(user, id);
    }

    @Operation(summary = "Payment by key")
    @GetMapping("/payments")
    public Map<String, Object> paymentByKey(@AuthenticationPrincipal User user, @RequestParam String idempotencyKey) {
        return payments.paymentByKey(user, idempotencyKey);
    }
}
