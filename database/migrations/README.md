# Migrations SQL HireLink (MariaDB / MySQL)

## Objectif
Rendre le schéma **explicite et reproductible** sans dépendre de `spring.jpa.hibernate.ddl-auto=update` en production.

| Environnement | `ddl-auto` recommandé | Migrations |
|---|---|---|
| Install propre | `validate` (après scripts) | `V000` (`-Fresh`) puis `V001`…`V014` |
| Mise à jour | `validate` | `V001`…`V014` (idempotents) |
| Application officielle locale | `validate` | migrations approuvées seulement, après sauvegarde |
| Tests automatisés | `create-drop` | schémas temporaires supprimés par le runner |

## Fichiers

| Fichier | Rôle |
|---|---|
| `V000__schema_baseline_mariadb.sql` | Schéma baseline (`CREATE TABLE`) — **uniquement** avec `-Fresh` |
| `V001__legal_acceptances.sql` | Consentements légaux |
| `V002__external_offers.sql` | Offres externes + sync |
| `V003__billing_invoice_org_nullable.sql` | Factures candidat (`organization_id` NULL) |
| `V004__external_offer_url_quality.sql` | Qualité URL / quarantaine |
| `V005__external_job_boards_ats.sql` | Boards ATS + colonnes |
| `V006__catalog_listings.sql` | Projection catalogue + Pour toi |
| `V008__catalog_salary_experience_sector.sql` | Filtres salaire / expérience / secteur du catalogue |
| `V009__support_requests.sql` | Messages de la page Support |
| `V010__user_avatar_mediumblob.sql` | Photos de profil : `user_avatars.data` en `MEDIUMBLOB` |
| `V011__organization_access.sql` | Accès des entreprises (désactivation réversible, retrait) |
| `V012__cv_import_drafts.sql` | Brouillons d’import CV et versions de profil restaurables |
| `V013__billing_promotions.sql` | Tables des promotions de facturation et leur journal d’événements |
| `R013__billing_promotions.sql` | Rollback V013 (supprime les deux tables et leurs données) |
| `V014__align_profile_schema.sql` | Colonnes de profil absentes du baseline et présentes sur HireLink |
| `R014__align_profile_schema.sql` | Rollback V014 (supprime ces cinq colonnes et leurs données) |
| `V015__catalog_term_moderation.sql` | Propositions du catalogue libres, publiées dans les suggestions après validation |
| `R015__catalog_term_moderation.sql` | Rollback V015 (supprime les propositions et validations) |
| `V036__plans_free_pro_2026_11_30.sql` | Formules Gratuit / Pro : `plan_tier` élargi à toutes les formules, colonnes offres (1re publication, mise en avant, vues), stock de vues sponsorisées, tables `application_views` et `expert_proofs`, textes du catalogue, Entreprise → HireLink Pro (sauvegardes `*_backup_v036`) |
| `R036__plans_free_pro_2026_11_30.sql` | Rollback V036 (restaure catalogue, formules, règle du pack CV ; retire colonnes et tables ajoutées ; l'élargissement de `plan_tier` est conservé) |

Il n’y a pas de `V007` (numéro non utilisé). Les tables `billing_promotions` et
`billing_promotion_events`, auparavant créées uniquement par Hibernate, sont désormais
gérées explicitement par V013 afin de fonctionner avec `ddl-auto=validate`.

Le schéma officiel `hirelink` a reçu V028 de façon additive après une sauvegarde complète. Ne pas utiliser le runner sur cette base. Les tests automatisés créent des schémas temporaires via `scripts/TESTS-BACKEND-TEMP.ps1`; ils ne nécessitent pas le runner de migrations.

Le runner n’accepte que les noms `hirelink_ci_tmp_<12 hex>_<suffix>`. Il refuse `hirelink` et les anciens schémas permanents `hirelink_test`. `-Fresh` peut supprimer uniquement un schéma temporaire correspondant à ce motif; ne l’utilisez jamais sur une base contenant des données à conserver.

## Application (PowerShell)

```powershell
# Pour les tests automatisés, utiliser le runner temporaire:
.\scripts\TESTS-BACKEND-TEMP.ps1
```

V000 contient des `DROP TABLE`; ne l’exécutez jamais sur `hirelink` ni sur une base durable.

Pour annuler V013, exécutez `R013__billing_promotions.sql`; pour annuler V014, exécutez
`R014__align_profile_schema.sql`. Pour V015, exécutez `R015__catalog_term_moderation.sql`.
Les rollbacks ne doivent être exécutés que sur un schéma temporaire explicitement ciblé.
Les autres rollbacks s’exécutent uniquement sur une base de test ciblée.

## Validation Hibernate

```
spring.jpa.hibernate.ddl-auto=validate
```

Voir aussi `docs/MIGRATIONS.md` et `docs/HIRELINK_INSTALL_WINDOWS.md`.
