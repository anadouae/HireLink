package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.BillingInvoice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Fournisseur fictif. Il ne reçoit aucune donnée bancaire et ne contacte aucun réseau de paiement. */
@Component
public class MockPaymentProvider implements PaymentProvider {

    @Override
    public String name() {
        return CardReceipt.providerCode();
    }

    @Override
    public Outcome charge(BillingInvoice invoice, String scenario) {
        String reference = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        if ("SUCCESS".equals(scenario)) {
            return new Outcome(true, reference, null);
        }
        if ("FAILURE".equals(scenario)) {
            return new Outcome(false, reference, "Le paiement a été refusé.");
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scénario de paiement inconnu.");
    }

    @Override
    public Outcome authorize(String amountTtc, String currency, String description, String scenario) {
        String reference = "AUTH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        if ("SUCCESS".equals(scenario)) {
            return new Outcome(true, reference, null);
        }
        if ("FAILURE".equals(scenario)) {
            return new Outcome(false, reference, "L'autorisation a été refusée.");
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Scénario de paiement inconnu.");
    }

    @Override
    public Outcome capture(String authorizationRef, String scenario) {
        String reference = "CAP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        if (authorizationRef == null || !authorizationRef.startsWith("AUTH-")) {
            return new Outcome(false, reference, "Aucune autorisation à capturer.");
        }
        if (!"SUCCESS".equals(scenario)) {
            return new Outcome(false, reference, "La capture a été refusée.");
        }
        return new Outcome(true, reference, null);
    }

    @Override
    public Outcome voidAuthorization(String authorizationRef) {
        // Une libération est toujours acceptée : si l'autorisation n'existe plus, le montant est déjà libre.
        String reference = "VOID-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        return new Outcome(true, reference, null);
    }

    @Override
    public Outcome refund(String captureRef, String amountTtc, String currency, String reason) {
        String reference = "REF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        if (captureRef == null || captureRef.isBlank()) {
            return new Outcome(false, reference, "Aucun paiement capturé à rembourser.");
        }
        return new Outcome(true, reference, null);
    }
}
