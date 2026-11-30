package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Pack ponctuel de preparation (distinct des abonnements HireLink). */
@Entity
@Table(name = "prep_packs", indexes = {
        @Index(name = "idx_prep_packs_active", columnList = "active, sort_order")
})
public class PrepPack {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String code;

    @Column(nullable = false, length = 120)
    private String label;

    @Column(length = 2000)
    private String description;

    @Column(name = "content_summary", length = 2000)
    private String contentSummary;

    @Column(name = "price_ttc_mad", nullable = false)
    private int priceTtcMad;

    @Column(nullable = false, length = 8)
    private String currency = "MAD";

    /** Part de l'expert sur chaque séance terminée, en % du prix payé ; le reste revient à la plateforme. */
    @Column(name = "expert_share_pct", nullable = false)
    @org.hibernate.annotations.ColumnDefault("85")
    private int expertSharePct = 85;

    /** Nombre de séances de l'accompagnement, durée par défaut d'une séance et fenêtre pour les tenir. */
    @Column(name = "session_count", nullable = false)
    @org.hibernate.annotations.ColumnDefault("1")
    private int sessionCount = 1;

    @Column(name = "session_minutes", nullable = false)
    @org.hibernate.annotations.ColumnDefault("60")
    private int sessionMinutes = 60;

    @Column(name = "duration_weeks", nullable = false)
    @org.hibernate.annotations.ColumnDefault("2")
    private int durationWeeks = 2;

    /** Programme : une ligne par séance, « minutes|contenu » (minutes facultatives = durée par défaut). */
    @Column(name = "session_plan", length = 3000)
    private String sessionPlan;

    /** Documents remis, séparés par « · » (comme le contenu). */
    @Column(name = "included_documents", length = 2000)
    private String includedDocuments;

    /** Contact direct avec l'expert pendant toute la durée de l'accompagnement (messagerie ouverte entre les séances). */
    @Column(name = "direct_contact", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private boolean directContact;

    /** Formule d'abonnement qui inclut ce pack (ex. PERFORMANCE), null si aucun. */
    @Column(name = "included_plan", length = 32)
    private String includedPlan;

    /** Règle d'inclusion : YEARLY (abonnés annuels, 1 par période annuelle) ou AFTER_3_MONTHS (après 3 mois payés, 1 par 12 mois). */
    @Column(name = "included_rule", length = 20)
    private String includedRule;

    /** Nombre d'offres visées que le candidat peut rattacher à la réservation. */
    @Column(name = "max_target_offers", nullable = false)
    @org.hibernate.annotations.ColumnDefault("1")
    private int maxTargetOffers = 1;

    /** Délai de réponse attendu de l'expert, en heures ouvrées. */
    @Column(name = "contact_response_hours")
    private Integer contactResponseHours;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getContentSummary() { return contentSummary; }
    public void setContentSummary(String contentSummary) { this.contentSummary = contentSummary; }
    public int getPriceTtcMad() { return priceTtcMad; }
    public void setPriceTtcMad(int priceTtcMad) { this.priceTtcMad = priceTtcMad; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public int getExpertSharePct() { return expertSharePct; }
    public void setExpertSharePct(int expertSharePct) { this.expertSharePct = expertSharePct; }
    public int getSessionCount() { return sessionCount; }
    public void setSessionCount(int v) { this.sessionCount = v; }
    public int getSessionMinutes() { return sessionMinutes; }
    public void setSessionMinutes(int v) { this.sessionMinutes = v; }
    public int getDurationWeeks() { return durationWeeks; }
    public void setDurationWeeks(int v) { this.durationWeeks = v; }
    public String getSessionPlan() { return sessionPlan; }
    public void setSessionPlan(String v) { this.sessionPlan = v; }
    public String getIncludedDocuments() { return includedDocuments; }
    public void setIncludedDocuments(String v) { this.includedDocuments = v; }
    public boolean isDirectContact() { return directContact; }
    public void setDirectContact(boolean v) { this.directContact = v; }
    public String getIncludedPlan() { return includedPlan; }
    public void setIncludedPlan(String v) { this.includedPlan = v; }
    public String getIncludedRule() { return includedRule == null ? "YEARLY" : includedRule; }
    public void setIncludedRule(String v) { this.includedRule = v; }
    public int getMaxTargetOffers() { return maxTargetOffers; }
    public void setMaxTargetOffers(int v) { this.maxTargetOffers = v; }
    public Integer getContactResponseHours() { return contactResponseHours; }
    public void setContactResponseHours(Integer v) { this.contactResponseHours = v; }

    /** Séance n (à partir de 1) : durée et contenu tirés du programme. */
    public record Session(int no, int minutes, String title) {}

    public java.util.List<Session> sessions() {
        String[] lines = sessionPlan == null ? new String[0] : sessionPlan.split("\\r?\\n");
        java.util.List<Session> out = new java.util.ArrayList<>();
        for (int i = 0; i < Math.max(1, sessionCount); i++) {
            String line = i < lines.length ? lines[i].trim() : "";
            int minutes = sessionMinutes;
            String title = line;
            int bar = line.indexOf('|');
            if (bar > 0) {
                try { minutes = Integer.parseInt(line.substring(0, bar).trim()); } catch (NumberFormatException ignored) { }
                title = line.substring(bar + 1).trim();
            }
            out.add(new Session(i + 1, minutes, title.isEmpty() ? "Séance " + (i + 1) : title));
        }
        return out;
    }

    public Session session(int no) {
        java.util.List<Session> all = sessions();
        return all.get(Math.max(0, Math.min(all.size() - 1, no - 1)));
    }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
