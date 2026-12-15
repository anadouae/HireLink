package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.BillingInvoice;

/**
 * Fournisseur de paiement. L'implémentation actuelle est fictive.
 * Une intégration réelle pourra s'ajouter ici sans réécrire la facturation.
 *
 * <p>Un pack expert suit un cycle en deux temps : {@link #authorize} bloque le montant sans le débiter,
 * puis {@link #capture} le débite à l'acceptation de l'expert. Tant que rien n'est capturé,
 * {@link #voidAuthorization} libère le montant (refus, annulation, expiration).</p>
 */
public interface PaymentProvider {
    String name();

    /** Débit immédiat, utilisé pour les abonnements. */
    Outcome charge(BillingInvoice invoice, String scenario);

    /** Bloque le montant sur le moyen de paiement, sans aucun débit ni facture. */
    Outcome authorize(String amountTtc, String currency, String description, String scenario);

    /** Débite une autorisation existante (capture après acceptation de l'expert). */
    Outcome capture(String authorizationRef, String scenario);

    /** Libère une autorisation non capturée : aucun débit n'a lieu. */
    Outcome voidAuthorization(String authorizationRef);

    /** Rembourse une partie du montant capturé (une séance du pack, commission incluse). */
    Outcome refund(String captureRef, String amountTtc, String currency, String reason);

    record Outcome(boolean success, String reference, String reason) {}
}
