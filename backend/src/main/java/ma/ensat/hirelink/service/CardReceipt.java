package ma.ensat.hirelink.service;

import java.util.Map;

/**
 * Extrait uniquement les 4 derniers chiffres et la marque pour le reçu.
 * Le numéro complet et le cryptogramme ne sont jamais conservés.
 */
public final class CardReceipt {

    public final String last4;
    public final String brand;

    public CardReceipt(String last4, String brand) {
        this.last4 = last4;
        this.brand = brand;
    }

    public static CardReceipt from(Map<String, Object> body) {
        if (body == null) return new CardReceipt(null, null);
        String pan = first(body, "cardNumber", "pan", "number", "card", "cardnumber");
        String last4 = first(body, "cardLast4", "last4", "card_last4");
        String brand = first(body, "cardBrand", "brand", "card_brand");
        if (pan != null) {
            String digits = pan.replaceAll("\\D", "");
            if (digits.length() >= 4) {
                last4 = digits.substring(digits.length() - 4);
            }
            if (brand == null || brand.isBlank()) {
                brand = brandOf(digits);
            }
        }
        if ((brand == null || brand.isBlank()) && last4 != null && !last4.isBlank()) {
            brand = "Carte";
        }
        return new CardReceipt(blankToNull(last4), blankToNull(brand));
    }

    /** Libellé technique stocké et exposé à l'API. Jamais MOCK ni « simulé ». */
    public static String providerCode() {
        return "CARD";
    }

    public static String displayProvider(String stored) {
        if (stored == null || stored.isBlank()) return providerCode();
        if ("MOCK".equalsIgnoreCase(stored) || "SIM".equalsIgnoreCase(stored)) return providerCode();
        return stored;
    }

    public static String brandOf(String digits) {
        if (digits == null || digits.isEmpty()) return "Carte";
        char c = digits.charAt(0);
        if (c == '4') return "Visa";
        if (c == '5') return "Mastercard";
        if (c == '3') return "American Express";
        if (c == '6') return "Discover";
        return "Carte";
    }

    private static String first(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            for (Map.Entry<String, Object> e : body.entrySet()) {
                if (e.getKey() != null && e.getKey().replace("_", "").equalsIgnoreCase(key.replace("_", ""))
                        && e.getValue() != null) {
                    String v = String.valueOf(e.getValue()).trim();
                    if (!v.isEmpty()) return v;
                }
            }
        }
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
