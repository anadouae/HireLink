> **État au 30/11/2026, certaines parties peuvent être dépassées.** Ce document est un instantané. Les formules, rôles et parcours en vigueur sont décrits dans `docs/FORMULES_GRATUIT_PRO_2026-11-30.md`, `docs/ACTEURS_FONCTIONNALITES_REGLES.md` et le README.

# Audit de la base `hirelink` : données obsolètes — 30/11/2026

**Mode : LECTURE SEULE.** Uniquement des `SELECT` / `SHOW` / `DESCRIBE` sur l'unique base `hirelink` (MariaDB XAMPP, PC d'EL). Aucune écriture, aucun dump, aucune autre base.
**Rien n'a été exécuté.** Tout le SQL ci-dessous est une **proposition** à valider par EL avant d'en faire une migration `V039`.

Référence : code `C:\Users\daurinia\Desktop\HireLink` (backend `ma.ensat.hirelink`, `database\migrations` V000→V038, frontend), `PlanSettings`, `PlanTier`, `docs\COMPTES_DE_TEST.md`.

> ⚠️ La base bougeait pendant l'audit (tests E2E en cours, ~22h20–22h40 heure de Casablanca, UTC+0) : par exemple les utilisateurs 161 à 164, les factures 18 à 20 et les candidatures 267 à 270 sont apparus en cours d'audit. Les comptes sont ceux **au moment de chaque requête**.
> Photo finale : 65 tables, 147 users, 45 organisations, 146 offres, 229 candidatures, 535 lignes d'historique, 16 factures, 5 transactions, 1 356 notifications, 1 885 audit_logs, 1 106 sessions.

Légende du classement : **MIGRER** (aligner sur la logique actuelle) · **NETTOYER** (supprimer : données de test ou sans valeur) · **GARDER** (historique légitime) · **CODE** (le problème vient du code, pas des données).

---

## 1. Motifs de refus

| Où | Constat | Lignes | Classement |
|---|---|---:|---|
| `refusal_reason_catalog` | ids 1–7 = anciens codes, `active=0` ; ids 13–18 = REF01–REF06, `active=1` | 7 inactifs / 6 actifs | **GARDER** |
| `applications.refusal_reason_code` | Candidatures REJECTED avec un ancien code : PROFILE_MISMATCH 20, EXPERIENCE_LEVEL 10, SALARY_EXPECTATION 9, LANGUAGE_GAP 4, OTHER_CATALOG 3, LOCATION_UNAVAILABLE 1, PROCESS_WITHDRAW_ORG 1 | **48** (toutes REJECTED) | **GARDER** (sauf 265, test) |
| `applications.rejection_reason` | Texte exact d'un ancien libellé recopié sur la candidature | 44 | GARDER |
| `applications` 265 | Refus E2E d'aujourd'hui avec PROFILE_MISMATCH (avant correctif) | 1 | **NETTOYER / MIGRER** (donnée de test) |
| `application_status_history.payload_json` | Contient un ancien libellé / un ancien code | 44 / 2 | GARDER |
| `notifications.body` | Contient un ancien libellé | 44 | GARDER |
| `audit_logs.detail` | Contient un ancien code | 1 | GARDER (audit immuable) |
| `sent_emails.subject` | Ancien libellé | 0 | — |
| `ai_usage_logs` | Aucune référence aux codes ; features `refusal-draft` 7, `DRAFT_REFUSAL` 1 (nom d'époque DataSeeder) | 0 | GARDER |
| REJECTED sans code | — | 0 | — |

**Pourquoi garder ?** Le candidat a reçu ce motif (notification, historique). Le réécrire changerait ce que des personnes ont réellement vu. Le serveur refuse déjà les codes inactifs pour tout **nouveau** refus. Les lignes inactives du catalogue servent aussi de référence pour lire les 48 anciens codes.

SQL possible (non recommandé, **réécrit l'historique visible du candidat**) :
```sql
-- Option B (déconseillée) : remapper le CODE seulement, sans toucher au texte montré au candidat
UPDATE applications SET refusal_reason_code = CASE refusal_reason_code
  WHEN 'PROFILE_MISMATCH' THEN 'REF01' WHEN 'EXPERIENCE_LEVEL' THEN 'REF02'
  WHEN 'PROCESS_WITHDRAW_ORG' THEN 'REF05'
  ELSE 'REF06' END   -- LANGUAGE_GAP, LOCATION_UNAVAILABLE, SALARY_EXPECTATION, OTHER_CATALOG → « Autre »
WHERE refusal_reason_code IN ('PROFILE_MISMATCH','EXPERIENCE_LEVEL','LANGUAGE_GAP','LOCATION_UNAVAILABLE','SALARY_EXPECTATION','PROCESS_WITHDRAW_ORG','OTHER_CATALOG');
-- Risque : MOYEN. 48 refus de vrais comptes de démo ; le code ne correspond plus au texte d'époque ; perte d'information (4 motifs fondus dans « Autre »).
```
Recommandé (test seulement) :
```sql
-- Candidature E2E 265 (refus avec motif retiré pendant le test)
UPDATE applications SET refusal_reason_code='REF01', rejection_reason='Profil non conforme aux exigences.' WHERE id=265;
-- ou suppression complète de la candidature de test (cascade application_views ; historique sans FK à purger à la main) :
-- DELETE FROM application_status_history WHERE application_id=265; DELETE FROM applications WHERE id=265;
-- Risque : FAIBLE (donnée de test E2E).
```

---

## 2. Formules (plan tiers), prix, crédits

### 2.1 Comptes et entreprises
| Où | Constat | Lignes | Classement |
|---|---|---:|---|
| `users.plan_tier` NULL | aucun (le compte 160 a été corrigé) | 0 | — |
| `users.plan_tier` ACCES / PREMIUM / ENTREPRISE | aucun | 0 | — |
| `users` CANDIDAT | GRATUIT 30, PERFORMANCE 8 | 38 | OK |
| `users` RECRUTEUR | ESSENTIEL 83, PROFESSIONNEL 16 | 99 | OK |
| `users` ADMINISTRATEUR / FORMATEUR | `plan_tier = ESSENTIEL` (sans objet pour ces rôles ; `normalize()` donnerait la même chose) | 1 + 7 | GARDER |
| `organizations.plan_tier` | ESSENTIEL 38, PROFESSIONNEL 7 ; ENTREPRISE/ACCES/PREMIUM 0 | 45 | OK |
| Incohérence user ↔ entreprise | n.bennani (2) et k.benali (3) sont en ESSENTIEL alors qu'Atlas Digital (org 1) est PROFESSIONNEL | **2** | **MIGRER** |
| Entreprises Pro **sans échéance** | Atlantic Cloud (30), Kasbah Analytics (31), Bouregreg Pay (32), Solaris Nord (33), Nova RH (35) : PROFESSIONNEL, `subscription_ends_at` NULL ; seules traces de paiement : factures « Premium » 1–5 (REGLEE, sans transaction) | **5** | **À décider** (démo à garder Pro, ou passage en Gratuit) |
| Candidats Pro **sans échéance** | ids 6, 69, 75, 76, 82 : PERFORMANCE, `subscription_ends_at` NULL, aucune facture | **5** | **À décider** |
| Schéma `ENUM` de `users/organizations.plan_tier` | contient encore ENTREPRISE, ACCES, PREMIUM | — | GARDER tant que `PlanTier.java` les garde (alias de lecture) |

```sql
-- 2.1.a Aligner les 2 recruteurs d'Atlas Digital sur la formule de leur entreprise
UPDATE users u JOIN memberships m ON m.user_id=u.id JOIN organizations o ON o.id=m.organization_id
SET u.plan_tier = o.plan_tier
WHERE u.role='RECRUTEUR' AND u.plan_tier <> o.plan_tier;      -- 2 lignes aujourd'hui (ids 2, 3)
-- Risque : FAIBLE (la formule d'équipe est portée par l'entreprise).

-- 2.1.b (option, si EL veut que « Pro » corresponde toujours à un paiement réel)
UPDATE organizations SET plan_tier='ESSENTIEL' WHERE plan_tier='PROFESSIONNEL' AND subscription_ends_at IS NULL;   -- 5
UPDATE users SET plan_tier='GRATUIT' WHERE role='CANDIDAT' AND plan_tier='PERFORMANCE' AND subscription_ends_at IS NULL;  -- 5
-- Alternative : leur donner une échéance explicite (ex. +1 an) pour les garder Pro.
-- Risque : MOYEN. Ces comptes de démo perdent les fonctions Pro (score, mise en avant, crédits 400/500).
```

> **Décidé le 2026-12-10** : les 5 candidats et les 5 entreprises restent Pro avec une échéance explicite.
> Règle appliquée : fin de la période payée si elle court encore (Atlantic Cloud → 06/10/2027, Bouregreg Pay → 02/10/2027),
> sinon création du compte + 1 an. La cause est corrigée à la source : un candidat PERFORMANCE créé par `DataSeeder` reçoit désormais une échéance.

### 2.2 Catalogue `commercial_plans`
| Code | Libellé | Crédits | Prix mois/an | Constat | Classement |
|---|---|---:|---|---|---|
| ESSENTIEL | Gratuit | 5 | 0/0 | conforme à PlanSettings | OK |
| PROFESSIONNEL | HireLink Pro | 400 | 299/2990 | conforme | OK |
| GRATUIT | Gratuit | 5 | 0/0 | conforme | OK |
| PERFORMANCE | Pro | 500 | 49/490 | conforme | OK |
| **ENTREPRISE** | « HireLink Pro » | 400 | **699/6990** | ancien prix Entreprise ; libellé trompeur. `retireLegacy("ENTREPRISE")` devrait le remettre à 0 au démarrage, mais ce n'est pas le cas en base | **MIGRER** |
| **ACCES** | Accès | **20** | 0/0 | ancien crédit, marqueurs « [RETIRÉ Vague 2…] » ×2 dans `features` | **MIGRER** (ou supprimer) |
| **PREMIUM** | Premium | **200** | 0/0 | ancien crédit, marqueurs « [RETIRÉ…] » ×2, « Couronne Premium » | **MIGRER** (ou supprimer) |

Les anciennes valeurs « Essentiel / Professionnel / Entreprise », 0/100/200 crédits et « Performance 40 crédits » n'existent plus que dans `commercial_plans_backup_v036` (voir § 6). Aucune table `ai_credit*` : les crédits se calculent depuis `ai_usage_logs`.

```sql
-- 2.2 Neutraliser les 3 codes retirés (BillingCatalogService.RETIRED_CODES) sans les supprimer
--     (billing_invoices.plan_code = 'PREMIUM' sur 8 factures : texte libre, pas de FK)
UPDATE commercial_plans SET monthly_mad=0, yearly_mad=0, credits=0,
       label=CONCAT('Ancienne formule ', code), features='Formule retirée (historique des factures).'
WHERE code IN ('ACCES','PREMIUM','ENTREPRISE');
-- Option plus radicale : DELETE FROM commercial_plans WHERE code IN ('ACCES','PREMIUM','ENTREPRISE');
--   (à vérifier : PlanCatalogMigrationService ne les recrée pas, BillingCatalogService.ensure… n'en dépend pas)
-- Risque : FAIBLE (non vendues ; vérifier que l'admin et /billing/public-plans les masquent déjà).
```

### 2.3 Factures `billing_invoices` (16 lignes en fin d'audit)
| Constat | Lignes | Classement |
|---|---:|---|
| `plan_code='PREMIUM'`, libellé « Premium » (ids 1–5, 10, 13, 14) | 8 | **GARDER** (document comptable émis) |
| PERFORMANCE « Performance » à **390 MAD/an** (ancien prix ; ids 11, 12, candidate 10) | 2 | GARDER |
| `status='REGLEE'` (ancien statut, lu comme PAYEE par `BillingInvoice.canonicalStatus`) ids 1–5 | 5 | **MIGRER** (équivalent strict) |
| PERFORMANCE « HireLink Pro candidat » ids 18–20 (E2E « pack après 3 mois », user 162, créées pendant l'audit) | 3 | **NETTOYER** (test) |

```sql
UPDATE billing_invoices SET status='PAYEE' WHERE status='REGLEE';   -- 5 ; affichage identique ; risque FAIBLE
```
Une facture émise ne se réécrit pas (libellé, prix) : on garde « Premium » et 390 MAD comme trace de ce qui a été facturé.

---

## 3. Kit d'entretien (retiré)

| Où | Constat | Lignes | Classement |
|---|---|---:|---|
| Tables / colonnes `*kit*`, `*template*` | aucune | 0 | — |
| Code backend + frontend | aucune référence à interview-kit / kit d'entretien | 0 | OK |
| `ai_usage_logs.feature='interview-kit'` | 06/10 → 10/11/2026, 2 utilisateurs, 13 crédits | **13** | **GARDER** (journal de consommation réelle) |
| `ai_usage_logs.feature='interview-prep'` | 06/10 → 25/10/2026 | 5 | GARDER |
| `ai_usage_logs.feature='PREPARE_INTERVIEW'` | ligne DataSeeder du 06/10 | 1 | GARDER ou NETTOYER (seed) |
| Documentation | `docs\CDC_V4_THEORIE_VERS_CODE.md`, `docs\ecart-ef73-grille-entretien.md`, `docs\HIRELINK_PRODUCT_REALITY_AUDIT.md`, `docs\rapport-refonte-ux-phase-a.md` parlent encore de l'API `/ai/interview-kit` | 4 fichiers | **DOC à mettre à jour** |

Note : les 13 crédits « interview-kit » de novembre comptaient dans le quota mensuel de novembre ; sans effet à partir du 01/12.

---

## 4. Paiements

| Où | Constat | Lignes | Classement |
|---|---|---:|---|
| `payment_transactions.provider='MOCK'`, `reference_code='SIM-…'` | ids 1–4, factures 10–13 (Atlas Digital 299 ×2, candidat@hirelink.ma 390 ×2), 12–14/11 | **4** | **MIGRER** ou **CODE** (voir ci-dessous) |
| `payment_transactions.provider='CARD'` | id 8, Visa •••• 1111, facture 17 (E2E) | 1 | OK |
| Visibilité : `provider` | masqué : `CardReceipt.displayProvider()` affiche CARD | — | OK |
| Visibilité : **références `SIM-…`** | **visibles** : `billing_invoices.transaction_ref` (factures 10–13) est renvoyé par l'API (`BillingCatalogService` l.311) et imprimé dans le PDF (« Transaction SIM-… », `InvoicePdfService` l.97) | 4 factures | **MIGRER + CODE** |
| `audit_logs.action='PREP_PAY_SIM_OK'` | id 2066 (24/11), détail `SIM-PREP-…` ; action absente du code actuel (`PREP_PAY_OK`) | 1 | GARDER (audit) |
| Facture **PAYEE sans transaction** | 16 (PACK_CV, 299, avant le correctif V038) ; 1–5 (seed REGLEE) ; 18–20 (E2E) | 1 + 5 + 3 | GARDER 1–5 ; 16 = test |
| Factures **NON_PAYEE** | **14** (Atlas Digital, Premium 299, 15/11) ; **15** (gratuit.candidat, Pro 49, 30/11, essai de passage en Pro) | 2 | **NETTOYER** |
| `prep_reservations` 2 | PENDING / UNPAID (candidat 10, 29/11) | 1 | GARDER ou NETTOYER |

```sql
-- 4.a Les 4 paiements simulés : soit les garder et masquer « SIM- » dans le code (recommandé, aucune réécriture),
--     soit renommer (réécrit des références comptables, même fictives) :
UPDATE payment_transactions SET provider='CARD' WHERE provider='MOCK';                                   -- 4
UPDATE payment_transactions SET reference_code=CONCAT('PAY-',SUBSTRING(reference_code,5)) WHERE reference_code LIKE 'SIM-%';  -- 4
UPDATE billing_invoices    SET transaction_ref=CONCAT('PAY-',SUBSTRING(transaction_ref,5)) WHERE transaction_ref LIKE 'SIM-%';  -- 4
-- Risque : MOYEN. Aucun vrai argent, mais on maquille l'origine simulée ; card_last4/brand resteront NULL (pas de carte réelle).

-- 4.b Factures impayées de test (aucune transaction liée ; vérifié : 0 ligne dans payment_transactions)
DELETE FROM billing_invoices WHERE id IN (14,15) AND status='NON_PAYEE'
  AND NOT EXISTS (SELECT 1 FROM payment_transactions p WHERE p.invoice_id IN (14,15));
-- Risque : FAIBLE. Alternative conforme à la comptabilité : émettre un avoir (cancels_invoice_id) depuis l'admin.
```

---

## 5. Statuts / enums présents en base vs code

| Colonne | Valeurs en base | Hors code ? | Classement |
|---|---|---|---|
| `applications.status` | SUBMITTED 58, SCREENING 53, REJECTED 52, INTERVIEW 32, SHORTLISTED 22, WITHDRAWN 8 (photo 225) | non | OK |
| `applications.interview_status / kind / voir le fichier d'identifiants local (non versionné, non servi par l'application)` | SCHEDULED/CANCELLED ; HR/FINAL ; VISIO/ONSITE/PHONE/ASYNC | non | OK |
| `application_status_history` | `INTERVIEW_PLANNED` 2 (événement de la frise, écrit par le code actuel) | non | OK |
| `application_status_history` | **Libellés français au lieu des codes** : ids 620, 621, 622, 624, 625 (Reçues, Présélection, Shortlist, Entretien), candidatures 264–266, écrits **aujourd'hui** | **oui** | **CODE** (le déplacement par étape enregistre le libellé) + **MIGRER** |
| `applications` 265, 266 | REJECTED mais étape pipeline encore « Reçues » (SUBMITTED) | — | **CODE** (le refus ne met pas à jour l'étape) |
| `applications` 267–270 | SUBMITTED sans `pipeline_stage_id` (offre 165, E2E créé pendant l'audit) | — | CODE à vérifier |
| `offer_pipeline_stages.system_code` NULL | id 509 « Evaluation technique » (étape personnalisée, offre 164) | non | OK (étapes perso autorisées) |
| `content_reports.status` | NOUVEAU 2, REJETE 3 ; plus de PENDING/ECARTE après V037 | non | OK |
| `prep_reservations.status / payment_status` | COMPLETED 12, CONFIRMED 2, PENDING 1, IN_PROGRESS 1 / PAID 15, UNPAID 1 | non | OK |
| `trainers.status / verification_status` | ACTIVE 8 / APPROVED 7, PENDING 1 (Ilyas, voulu) | non | OK |
| `expert_applications` | 0 ligne (mais audit `EXPERT_APPLICATION` 2, `EXPERT_APPROVED` 2) | — | GARDER |
| `organizations.verification_status` | REGISTRY_MATCH 25, **ADMIN_APPROVED 15**, DOMAIN_EMAIL 2, WAITING_REGISTRY 1, NEED_CORPORATE_EMAIL 1, PENDING 1 | **ADMIN_APPROVED** n'est ni écrit ni lu par le code (l'admin ne peut plus que retirer : ADMIN_REVOKED). Le badge dépend de `verified` | **GARDER** (trace de la méthode) |
| `users.verification_status` | ADMIN_APPROVED 43, PENDING 39, NULL 34, REGISTRY_MATCH 22, … | idem | GARDER |
| `billing_invoices.status` | PAYEE, REGLEE 5, NON_PAYEE | REGLEE = alias | MIGRER (§ 2.3) |
| `notifications.kind` | ASSIGN 67, FOLLOW 10, MODERATION 1, PIPELINE 1 plus émis hors DataSeeder | oui | GARDER (historique) |
| `ai_usage_logs.feature` | interview-kit, interview-prep, DRAFT_REFUSAL, PREPARE_INTERVIEW | oui | GARDER (§ 3) |
| `audit_logs.action` | PREP_PAY_SIM_OK 1 | oui | GARDER |
| `user_sessions.revoked_reason` | PROBE 10, PROBE_CLEANUP 18, RECIPE_L1 6, « probe lot 34 » 1 (sondes de test) | oui | NETTOYER (option) |
| Démo : Nova Talents (47) / Atlas Startup (48) | vérifiées (`verified=1`, DOMAIN_EMAIL / AUTO_EMAIL) | — | OK |

```sql
-- 5.a Remettre des codes dans l'historique (5 lignes de test, candidatures 264–266)
UPDATE application_status_history SET from_status = CASE from_status
   WHEN 'Reçues' THEN 'SUBMITTED' WHEN 'Présélection' THEN 'SCREENING' WHEN 'Shortlist' THEN 'SHORTLISTED' WHEN 'Entretien' THEN 'INTERVIEW' ELSE from_status END,
 to_status = CASE to_status
   WHEN 'Reçues' THEN 'SUBMITTED' WHEN 'Présélection' THEN 'SCREENING' WHEN 'Shortlist' THEN 'SHORTLISTED' WHEN 'Entretien' THEN 'INTERVIEW' ELSE to_status END
WHERE BINARY from_status IN ('Reçues','Présélection','Shortlist','Entretien') OR BINARY to_status IN ('Reçues','Présélection','Shortlist','Entretien');
-- Risque : FAIBLE (données E2E), mais inutile tant que le CODE continue à écrire des libellés : corriger le code d'abord.
```

---

## 6. Tables et colonnes inutilisées

| Objet | Lignes | Références code | Classement |
|---|---:|---|---|
| `commercial_plans_backup_v036` (ancien catalogue : Essentiel 0 crédit, Professionnel 100, Entreprise 200 / 699 MAD, Performance 40) | 7 | 0 (seulement V036/V037/R036) | **NETTOYER** après validation des formules |
| `organizations_plan_backup_v036` | 43 | 0 | **NETTOYER** |
| `prep_packs_rule_backup_v036` (règle YEARLY) | 3 | 0 | **NETTOYER** |
| `organizations.active` (colonne « legacy », `legacyActive`, **plus lue** par le code) | **40 sur 45 à 0**, dont 39 entreprises qui ont des offres publiées (101 offres) | lue nulle part | **MIGRER** (mettre à 1 ; DROP impossible tant que l'entité la mappe) |
| `organizations.access_status` | 45 NULL (= active) | utilisée | OK |
| Tables vides mais utilisées par le code : billing_promotions, billing_promotion_events, catalog_for_you_run, catalog_term_submissions, company_follows, expert_access_tokens, expert_applications, expert_blocked_days, expert_slots, organization_events, organization_invitations, prep_availabilities, prep_earnings, prep_messages, prep_target_offers, support_requests, user_avatars, webauthn_credentials | 0 | oui | GARDER |
| Colonnes | toutes référencées (les `cv_import_*` le sont en JDBC dans `CvImport*Service`) | — | OK |

```sql
DROP TABLE IF EXISTS commercial_plans_backup_v036;      -- 7
DROP TABLE IF EXISTS organizations_plan_backup_v036;    -- 43
DROP TABLE IF EXISTS prep_packs_rule_backup_v036;       -- 3
-- Risque : FAIBLE pour l'application (0 référence), mais on PERD le retour arrière R036. EL a demandé « aucune sauvegarde en plus » → cohérent.
UPDATE organizations SET active = 1 WHERE active = 0;   -- 40 ; risque : AUCUN côté appli (colonne non lue), retire une fausse info « inactive ».
```

---

## 7. Lignes orphelines, comptes de test

### 7.1 Orphelins (colonnes sans FK)
| Où | Constat | Lignes | Classement |
|---|---|---:|---|
| `application_status_history` | id 503 → candidature 222 supprimée | 1 | NETTOYER |
| `notifications` | id 1517 → utilisateur 141 supprimé | 1 | NETTOYER |
| `user_sessions` | → utilisateurs 137 (2), 141 (1) supprimés | 3 | NETTOYER |
| `ai_usage_logs` | → utilisateur 42 supprimé (5 × cv-summary, 26/10) | 5 | GARDER (conso) ou NETTOYER |
| `audit_logs.actor_user_id` | → utilisateurs 38, 43, 137, 141, 143, 144 supprimés | 12 | **GARDER** (audit immuable, e-mail conservé dans `actor_email`) |
| `audit_logs.target_id` | APPLICATION disparue 6, OFFER supprimée 22 | 28 | GARDER |
| Autres colonnes sans FK (scorecards, alerts, reset tokens, legal, payments, assigned_org…) | 0 orphelin | 0 | OK |
| Jetons expirés | password_reset_tokens 1, email_otps 5 | 6 | NETTOYER (option) |

```sql
DELETE h FROM application_status_history h LEFT JOIN applications a ON a.id=h.application_id WHERE a.id IS NULL;  -- 1
DELETE n FROM notifications n LEFT JOIN users u ON u.id=n.user_id WHERE u.id IS NULL;                             -- 1
DELETE s FROM user_sessions s LEFT JOIN users u ON u.id=s.user_id WHERE u.id IS NULL;                             -- 3
DELETE FROM password_reset_tokens WHERE expires_at < NOW();                                                      -- 1
DELETE FROM email_otps WHERE expires_at < NOW();                                                                 -- 5
-- Risque : AUCUN (personne ne peut plus les lire).
```

### 7.2 Comptes de démo / test (vs `docs\COMPTES_DE_TEST.md`)
| Groupe | Comptes | Classement |
|---|---|---|
| Documentés (4 formules + 7 experts) | 146–149, 153–159 : **tous présents** | GARDER |
| Non documentés mais utilisés pour les avis experts | avis1/2/3.demo@hirelink.test (150–152) : 14 réservations COMPLETED | GARDER + **documenter** |
| Comptes E2E créés par les tests | 160–164 (`e2e+…@hirelink.test`), dont 162 en PERFORMANCE avec factures 18–20 et 1 `plan_pack_credits` | **NETTOYER** (après la fin des tests) |
| Offres E2E | 22 offres « E2E » (7 candidatures) | NETTOYER |
| Compte sonde | ghost.permcheck@hirelink.ma (142), RECRUTEUR **PROFESSIONNEL**, membre d'Atlas Digital | **NETTOYER** |
| Ère DataSeeder | admin@, candidat@, recruteur@hirelink.ma (1, 10, 11) ; 25 `recrutement.*@hirelink.ma` ; domaines `*-demo.ma` ; candidats gmail/outlook | GARDER (données de démo) |
| Désactivé | karim.zahraoui@gmail.com (90) | GARDER |

```sql
-- 7.2 Nettoyage des comptes E2E et sonde (À LANCER APRÈS l'arrêt des tests ; ordre important à cause des FK)
-- Prévisualiser d'abord :
SELECT id,email FROM users WHERE email LIKE 'e2e+%@hirelink.test' OR email='ghost.permcheck@hirelink.ma';
-- puis, par utilisateur : plan_pack_credits, billing_invoices (debtor_user_id), applications (+ history), memberships, sessions, notifications, puis users.
-- Les offres « E2E » : DELETE FROM job_offers WHERE title LIKE '%E2E%' (cascade étapes ; candidatures liées à supprimer avant).
-- Risque : FAIBLE si limité aux e-mails e2e+ et à l'id 142 ; vérifier qu'aucun vrai compte n'a « E2E » dans un titre d'offre.
```

---

## 8. Autres traces repérées
- `commercial_plans.ENTREPRISE` à 699/6990 alors que `PlanCatalogMigrationService.retireLegacy` le remet à 0 : le service n'a pas tourné sur ce profil (ou est conditionnel). À vérifier côté code.
- `organizations.active = 0` pour 40 entreprises qui publient pourtant : risque de confusion pour toute requête SQL ou export manuel (§ 6).
- Libellés de pipeline écrits dans l'historique (§ 5) : vrai bug actuel, pas un reste ancien.
- Références `SIM-` imprimées sur les factures PDF 10–13 (§ 4).

---

## Plan de mise à jour proposé — `V039__alignement_donnees_2026_12.sql` — **NON EXÉCUTÉ**

**Phase 0 (avant tout)** : arrêter les tests E2E et le test de charge ; corriger le CODE : (a) historique pipeline = codes, (b) refus → étape pipeline, (c) masquer `transaction_ref` commençant par `SIM-` dans l'API et le PDF.

**Phase 1 — sans risque (V039 partie A)**
1. `UPDATE billing_invoices SET status='PAYEE' WHERE status='REGLEE';` (5)
2. `UPDATE organizations SET active=1 WHERE active=0;` (40)
3. Neutraliser ACCES / PREMIUM / ENTREPRISE dans `commercial_plans` (3)
4. Aligner les recruteurs sur la formule de leur entreprise (2)
5. Supprimer les orphelins et jetons expirés (1 + 1 + 3 + 6)

**Phase 2 — nettoyage des tests (V039 partie B, après validation de la liste)**
6. Candidature 265 → REF01 (ou suppression), historique 620–625 → codes
7. Factures impayées 14 et 15 ; comptes E2E 160–164 et leurs données (factures 18–20, pack 1) ; compte sonde 142 ; 22 offres E2E
8. Sessions « PROBE / RECIPE » (35)

**Phase 3 — décisions d'EL**
9. 5 entreprises Pro et 5 candidats Pro sans échéance : garder Pro avec une échéance, ou passer en Gratuit
10. 4 paiements simulés : masquer en code (recommandé) ou renommer en CARD/PAY-
11. Supprimer les 3 tables `*_backup_v036` (perte du retour arrière R036)

**À garder tel quel (historique)** : 7 motifs inactifs du catalogue ; 48 refus avec ancien motif (+ 44 historiques, 44 notifications, 1 audit) ; factures « Premium » et 390 MAD ; logs IA interview-kit/prep ; ADMIN_APPROVED ; audit_logs orphelins ; notifications ASSIGN/FOLLOW/…

*Audit réalisé en lecture seule ; aucune requête d'écriture n'a été lancée sur `hirelink`.*
