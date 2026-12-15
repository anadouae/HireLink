# Formules Gratuit / Pro — 30/11/2026

Source unique des noms, prix et quotas : `backend/src/main/java/ma/ensat/hirelink/config/PlanSettings.java`.
Les prix affichés et facturés viennent du catalogue (`commercial_plans`, modifiable dans l'administration) ; les
valeurs de `PlanSettings` servent de semence et de repli. Codes en base inchangés :
ESSENTIEL = Gratuit entreprise, PROFESSIONNEL = HireLink Pro, ENTREPRISE = ancien code lu comme HireLink Pro,
GRATUIT = Gratuit candidat, PERFORMANCE = Pro candidat.

## Candidat
| | Gratuit | Pro |
|---|---|---|
| Recherche, candidatures illimitées, suivi | oui | oui |
| Crédits IA | 5 / 30 jours | 500 / mois |
| Score de compatibilité, « offres qui vous correspondent » | non (`CANDIDATE_MATCH_SCORE_PAID_ONLY`) | oui |
| Alerte instantanée (cloche + e-mail) offre ≥ 60 % | non | oui (`CANDIDATE_OFFER_ALERT_MIN_SCORE`) |
| Badge « Pro » sur les candidatures (visuel, sans effet sur l'ordre) | non | oui |
| Qui a vu mes candidatures | non | oui (dédoublonnage 30 min) |

## Entreprise
| | Gratuit | HireLink Pro |
|---|---|---|
| Offres publiées | 20 / mois civil (Africa/Casablanca) | illimitées (garde-fou technique 500 actives) |
| Candidatures de tous les profils, vues, nombre de candidats, logo | oui | oui |
| Entretiens (date, type, horaire) | oui | oui |
| Score de compatibilité (retiré côté serveur en Gratuit) | non | oui, filtre ≥ 80 % par défaut (réglable 80/60/40/tous) |
| Vues sponsorisées | — | 2000 / mois, interrupteur par offre, sans limite d'offres ni plafond par page |
| Crédits IA | 5 / mois | 5 / semaine (lundi) + 400 bonus / mois |
| Sièges | 1 | 5 (les espaces déjà au-delà gardent leurs membres) |

## Mise en avant
Uniquement dans la recherche candidat avec mots-clés (déjà filtrée par pertinence), hors tri par date. Toutes les offres activées passent en tête, sans plafond par page. Chaque affichage
en tête de page décompte une vue du stock de l'entreprise (débit atomique). À 0, l'offre revient au classement normal
sans badge. Le score de compatibilité n'est jamais modifié.

## Base de données
`database/migrations/V036__plans_free_pro_2026_11_30.sql` (additif, réexécutable, sauvegardes `*_backup_v036`) : élargit `plan_tier`
(users, organizations) à toutes les formules, ajoute colonnes de mise en avant et de vues, `application_views`, `expert_proofs`.
Retour arrière : `R036__plans_free_pro_2026_11_30.sql`. À appliquer avant de démarrer le nouveau backend
(`ddl-auto=validate`).

## Experts
Seuls les experts validés par l'administration (justificatifs : diplômes, certifications, références, portfolio) sont visibles
et réservables (contrôlé côté serveur). Note affichée en permanence : moyenne réelle, ou 3/5 de départ avec « Nouveau » sans avis.
Tri par défaut : pertinence pour le pack choisi ; tri optionnel par étoiles. Guide : `docs/GUIDE_TEST_FORMULES_ET_EXPERTS.md`.
