> **État au 30/11/2026, certaines parties peuvent être dépassées.** Ce document est un instantané. Les formules, rôles et parcours en vigueur sont décrits dans `docs/FORMULES_GRATUIT_PRO_2026-11-30.md`, `docs/ACTEURS_FONCTIONNALITES_REGLES.md` et le README.

# HireLink : rapport de cohérence globale

*Audit en lecture seule du 30/11/2026, heure de Casablanca (UTC+0). Instantané du code pris à **22 h 54** (copie dans un dossier temporaire, recopiée sur la box puis effacée du PC). Base `hirelink` interrogée entre 22 h 57 et 23 h 05 avec des SELECT, SHOW et DESCRIBE uniquement. Aucun fichier du dépôt, aucune configuration et aucune donnée n'ont été modifiés. Pas de git, pas de GitHub.*

*Une autre session modifie le code en ce moment : grille d'experts, aperçu de profil, choix obligatoire de l'expert, formulaire de profil expert, approbation, packs choisis par l'expert avec un maximum de 3, espace expert complet, et recherche d'offres avec index et pagination. Chaque point est donc classé selon trois états : **En cours de construction** (prévu par cette session, à revérifier une fois terminé), **Déconnecté** (un trou qui restera même quand ce travail sera fini, sauf s'il le corrige explicitement) et **Relié**. Le §8 donne l'état de la nouvelle vérification faite en fin d'audit.*

Chemins abrégés : `B/` = `backend/src/main/java/ma/ensat/hirelink/`, `F/` = `frontend/`. Numéros de ligne relevés à 22 h 54.

Ce rapport s'appuie sur les audits précédents sans les refaire : `AUDIT_BASE_OBSOLETE`, `AUDIT_ADMIN_SECURITE`, `rapport-tests-e2e-v3`, `audit-endpoints`.

---

## 0. Synthèse

| Brique | État | En une ligne |
|---|---|---|
| 1. Réservation de pack (choix → paiement → facture → activation → acceptation → planning → avis) | **Partiellement relié** | La chaîne fonctionne de bout en bout. En revanche, l'expert choisi n'est enregistré nulle part dans la facture (seulement dans le texte de la note), et si l'expert refuse, ce choix est effacé sans prévenir le candidat. Les demandes « HireLink choisit » payées ne sont attribuées par personne et n'arrivent dans aucune file. |
| 2. Espace expert (profil, avis, packs, limite, attente) | **Partiellement relié, en cours** (en nette amélioration à 23 h, voir §8) | La visibilité côté candidat est cohérente sur 5 points d'entrée. Mais les valeurs par défaut du modèle et de la base valent `APPROVED`, l'expert peut déjà ajouter n'importe quel pack lui-même sans limite ni nouvel examen, et son profil approuvé change en ligne sans modération. |
| 3. Espace admin | **Écart important** | L'admin actuel compte 11 sections et 1 rôle. Les 15 sections et 6 rôles restent une **proposition non construite**. L'admin ne voit aucune file « à traiter » pour les experts ou les packs, n'a pas de réglage de la limite de packs, aucun historique des changements de profil, aucun remboursement, et ne traite pas les signalements. |
| 4. Facturation | **Partiellement relié** | Les packs payés depuis le nouvel écran ont tous facture et transaction. Le reste est fragile : 17 factures d'abonnement payées sans transaction (dont 12 créées par les tests E2E), la facture 16 sans transaction, 13 réservations de démonstration « payées » sans facture, un paiement à 0 MAD enregistré comme « CARD », et une annulation par l'admin d'un pack payé qui ne crée ni avoir ni libération du crédit. |
| 5. Badge « Pack : … » | **Partiellement relié** | Il est chargé sur toutes les pages candidat, mais 19 pages sur 20 gardent l'ancienne version en cache (`?v=20261130pro`, `shell.css?v=20261105c`). Il se met à jour sans rechargement seulement sur la page des packs. Il affiche un pack payé même quand aucun expert n'est attribué. |
| 6. Le reste du parcours | Hérité des audits précédents | Il reste 37 routes sans écran, dont tout le module de signalements. `/prep/demo-accounts` donne **les mots de passe des comptes experts de démonstration à n'importe quel candidat connecté** (nouveau constat). |

**Les trois trous les plus graves, hors simulation de paiement acceptée :**
1. **Les mots de passe de démonstration sont visibles depuis la page des packs.** `GET /prep/demo-accounts` est accessible à tout compte connecté et renvoie l'e-mail et le mot de passe des 4 comptes de test et des 7 experts quand `hirelink.demo.enabled=true`, ce qui est le cas sur la vraie base. Un candidat peut donc se connecter comme un expert approuvé, accepter ou clôturer des séances et lire les messages d'autres candidats (`B/controller/PrepController.java:289-292`, `B/config/PlanTestAccountsSeeder.java:183-201`, `F/js/candidate-prep.js:166-175`).
2. **[Corrigé à 23 h 00 par V040, voir §8]** **L'approbation de l'expert pouvait être contournée par les valeurs par défaut.** `Trainer.verificationStatus` vaut `"APPROVED"` par défaut (`B/model/Trainer.java:90-92`, valeur par défaut de la colonne en base : `'APPROVED'`). Tout expert créé par un autre chemin que l'inscription (création par l'admin, candidature approuvée, script SQL) est donc approuvé sans aucune décision.
3. **[Maximum contrôlé côté serveur depuis 23 h 00 ; il reste l'ajout de packs sans nouvel examen et une limite que l'admin ne voit pas, voir §8]** **L'expert gère ses packs lui-même sans contrôle.** `PATCH /prep/trainer/me` accepte `domains` et `packIds` (`B/service/ExpertService.java:598-604`, `:664-673`), et le formulaire envoie `domains = packs cochés` (`F/js/trainer.js:479-490`). Le contrôle « pack ⊂ domaines » (`ExpertService.java:358-366`) ne sert donc à rien. Il n'y a ni maximum, ni nouvel examen, ni trace côté admin au-delà d'une ligne d'audit `EXPERT_PROFILE_UPDATED` sans détail. **En cours de construction** pour le maximum de 3, mais il faut s'assurer que le contrôle est fait côté serveur et qu'il couvre aussi `PUT /admin/prep/trainers/{id}/packs`.

---

## 1. Parcours de réservation d'un pack

### 1.1 Chaîne de bout en bout

| Étape | Écran | API | Service et base | État |
|---|---|---|---|---|
| Liste des packs | `F/js/candidate-prep.js:182` | `GET /prep/packs` | `PrepService.listActivePacks` (`B/service/PrepService.java:83`), table `prep_packs` (3 actifs : CV 299, ENTRETIEN 249, COMPLET 549) | Relié |
| Liste des experts et aperçu « Voir le profil » | `candidate-prep.js:106-160` (section experts actuelle) | `GET /prep/experts`, `GET /prep/experts/{id}`, `/photo` | `ExpertService.publishedExperts` (`:379-421`) et `publishedExpert` (`:471-497`), filtre `active && published && verified` et au moins un pack actif | Relié. **Grille après « Réserver » et aperçu avec suivant / précédent : en cours de construction** |
| Choix de l'expert dans le parcours | `candidate-prep.js:559-565`, liste `#prep-expert` avec « Laisser HireLink choisir » | `POST /prep/reservations {packId, note, trainerId}` (`PrepController.java:149-158`) | `PrepService.reserve` (`:242-276`) : expert actif, publié, vérifié et habilité sur ce pack, sinon erreur 400 ; enregistré dans `prep_reservations.trainer_id` | Relié côté serveur. **Choix obligatoire : en cours**. À ce jour, `trainerId` vide est accepté par le serveur (voir D3) |
| Pack inclus à 0 MAD | `candidate-prep.js:675` | `GET /prep/packs/{id}/inclusion` | `planCredits.available`, puis `amount_ttc=0` et `plan_credit_id` (`PrepService.java:266-275`) | Relié (réservation 19, crédit 2) |
| Paiement | `candidate-prep.js:752-790` envoie toujours `scenario:"SUCCESS"`, `cardLast4` et `cardBrand` | `POST /prep/reservations/{id}/pay` | `PrepService.pay` (`:309-367`) : clé d'idempotence, puis `PAID`, `CONFIRMED`, facture et transaction | Relié. Simulation **acceptée** |
| Facture | `findInvoice(ref)` (`:739-750`), `loadInvoices` (`:832-856`) | `GET /billing/invoices?scope=mine`, `/pdf` | `billing.issuePackInvoice` ; lien réservation → facture **seulement** par `payment_ref = transaction_ref` | Partiel (voir D5) |
| Activation, badge | `refreshPackBadge()` (`:785`, puis `app-shell.js:822-838`) | `GET /prep/reservations` | — | Partiel (§5) |
| Notification à l'expert | — | — | `pay()` : notification seulement si un expert est choisi (`:347-351`) | Partiel (voir D3) |
| L'expert accepte ou refuse | `F/js/trainer.js:125` | `POST /prep/trainer/reservations/{id}/accept|decline` | `PrepService.trainerDecision` (`:488-519`) | Partiel (voir D4) |
| Planning et séance | `candidate-prep.js:299-339` ; expert : `trainer.js:167-194` (créneaux) | `/planning`, `/availabilities`, `/book`, `/release`, `/trainer/slots` | `PrepScheduleService` : réservation impossible tant que l'expert n'a pas accepté (`PrepScheduleService.java:178, 411, 419`) | Relié. En base, **0 créneau `expert_slots`**, et 16 lignes `expert_weekly_hours` pour lesquelles l'expert n'a **aucun écran** (voir O4) |
| Messagerie | `candidate-prep.js:366, 960` ; expert `trainer.js:244, 280` ; admin (lecture seule) `admin.js:1544` | `/reservations/{id}/messages` | `prep_messages` : 0 ligne | Relié, jamais utilisé en base |
| Fin de séance, gain de l'expert | `trainer.js` ; admin : sélecteur de statut | `POST /trainer/reservations/{id}/complete` ; `PATCH /admin/prep/reservations/{id}/status` | `completeSession` (`:522-552`) et `setReservationStatus` (`:442-476`) appellent tous deux `earnings.recordFor` | Partiel (voir D6) |
| Avis | `candidate-prep.js:943` | `POST /reservations/{id}/rating` | `ExpertRatingService` : seulement si `COMPLETED` et qu'un expert est attribué ; les avis masqués sont exclus des moyennes (`findByTrainerIdInAndHiddenFalse`) | Relié |

### 1.2 Où l'expert choisi apparaît-il ensuite ?

| Endroit | Expert visible ? | Preuve |
|---|---|---|
| `prep_reservations.trainer_id` | Oui | `PrepService.java:264` |
| Étapes Paiement, Facture et Activation à l'écran | **En cours de construction** (annoncé) | — |
| Facture (base et PDF) | **Seulement dans la note** (texte libre « · expert X ») : `billing_invoices` n'a ni `reservation_id` ni `trainer_id` | `PrepService.java:336-340` ; colonnes de `billing_invoices` |
| Badge de la barre du haut | Non (le nom du pack seulement) | `app-shell.js:817` |
| Espace expert | Oui, une fois payé (`findPaidForTrainerUser`) | `PrepService.java:478-484` |
| Admin, réservations | Oui (liste « Expert » et « En attente de l'expert » ou « Acceptée ») | `admin.js:1318-1335` |
| Après un refus de l'expert | **Effacé** (`trainer = null`), la facture garde l'ancien nom | `PrepService.java:507-509` |

### 1.3 État en base (22 h 58)

- 19 réservations : 14 `COMPLETED`, 3 `CONFIRMED`, 1 `IN_PROGRESS`, 1 `PENDING`/`UNPAID`.
- **Les réservations 18 et 19 (utilisateur 166) sont payées sans aucun expert.** Personne n'est prévenu et elles attendent une attribution manuelle.
- **La réservation 1** (candidat 10, `IN_PROGRESS`, 310 MAD alors que le pack vaut 299) est rattachée à l'expert 1, « Amine Formateur », qui n'a **aucun compte utilisateur**, n'est pas publié et n'a aucun pack. Personne ne peut la faire avancer, sauf l'admin. Sa référence est `SIM-PREP-…` et elle n'a pas de facture.
- **La réservation 17** est `COMPLETED` alors que `trainer_accepted_at` est vide, et le journal ne contient aucun `PREP_TRAINER_ACCEPTED`. C'est un état créé par les tests, impossible à obtenir par l'interface, et il a produit le gain 2 (`DUE`, 254,15 MAD).
- **Les réservations 4 à 15** (démonstration) sont `COMPLETED` et `PAID`, avec des références `HL-DEMO-*`, **sans facture et sans gain**. Elles contredisent la règle « un pack payé = une facture » et faussent le tableau de bord des packs et les gains.

---

## 2. Espace expert et règles de visibilité

### 2.1 Les points d'entrée appliquent-ils la même règle ?

La règle visée : seul un expert approuvé et publié est visible, et seulement sur ses packs.

| Point d'entrée | Contrôle | État |
|---|---|---|
| Liste et recherche `GET /prep/experts?domaine&pack&sort` | `active && published && verified` et au moins un pack actif (`ExpertService.java:383-401`) | Relié |
| Fiche `GET /prep/experts/{id}` | Même contrôle (`:472-476`) | Relié |
| Photo | Même contrôle, sauf pour l'expert lui-même et l'admin (`:562-571`) | Relié |
| Réservation avec `trainerId` | Même contrôle et pack habilité (`PrepService.java:258-263`) | Relié |
| **Paiement** `pay()` | **L'expert n'est pas revérifié.** S'il est retiré ou refusé entre la réservation et le paiement, le paiement passe et l'expert est quand même prévenu | Déconnecté (D7) |
| « HireLink choisit » (`trainerId` vide) | **Aucune attribution automatique.** `ExpertMatchingService` calcule seulement un score d'affichage | Déconnecté (D3) |
| Attribution par l'admin `POST /admin/prep/reservations/{id}/assign` | `active && verified` et pack habilité, mais **pas `published`** (`PrepService.java:401-409`) ; l'écran ne filtre que `active` et le pack (`admin.js:1320`) | Partiel |
| Valeurs par défaut du modèle et de la base | `verification_status DEFAULT 'APPROVED'` (`Trainer.java:90-92`) | **Déconnecté** (synthèse, point 2) |
| Inscription d'un expert par lui-même | `PENDING` et non publié (`ExpertService.java:132-135`), les admins sont prévenus | Relié |
| Candidature expert approuvée par l'admin | `published=true` sans renseigner `verificationStatus`, qui hérite donc de la valeur par défaut `APPROVED` (`ExpertService.java:237`) | Relié par accident |

État en base : 8 fiches expert. Les experts 4 à 9 sont `APPROVED` et publiés, avec 1 à 2 packs chacun : aucun ne dépasse aujourd'hui une limite de 3. L'expert 10, Ilyas, est `PENDING` et non publié, avec 1 pack. L'expert 1 n'a pas de compte. `expert_applications` est vide. **Aucune photo** n'est en base, donc les cartes affichent des initiales.

### 2.2 Profil rempli par l'expert

| Champ | Accepté par l'API (`updateMe`, `:591-675`) | Formulaire de l'espace expert à 22 h 54 (`trainer.js:479-490`) | Affiché au candidat (`candidate-prep.js:114-160`) |
|---|---|---|---|
| Bio | Oui (40 à 1 500 caractères, texte brut) | Oui | Oui |
| Accroche, domaine principal et secondaires, années d'expérience, langues, certifications, compétences | Oui | **Non** | Oui |
| Centres d'intérêt | **Absent** (ni colonne ni champ) | Non | Non |
| Packs | Oui, sans maximum | Oui (cases à cocher) | Oui |

Résultat à l'instantané : **l'API accepte et l'écran candidat affiche plusieurs champs que l'expert ne peut pas remplir**. Seules les données de démonstration les contiennent. **Formulaire complet, bio mise en forme et centres d'intérêt : en cours de construction.** À vérifier une fois fini : la bio mise en forme doit être nettoyée côté serveur, avec une liste blanche de balises ou du Markdown converti puis échappé, et pas seulement à l'écran.

**Avis et étoiles** : `ExpertService.displayStars` (`:428-438`) met déjà `stars=3.0` et `isNew` quand il n'y a aucun avis, ce qui est relié côté API. L'affichage sur chaque carte de la grille est en cours. Il y a 13 avis en base, aucun masqué. L'expert peut répondre à un avis par l'API (`POST /trainer/ratings/{id}/reply`), mais **aucun écran ne le permet**.

### 2.3 Un profil approuvé change sans contrôle

Une fois `APPROVED`, l'expert peut changer sa bio, ses packs, ses domaines et sa photo, et tout est visible tout de suite (`updateMe` ne remet pas `PENDING`). L'admin ne voit ni la version précédente ni ce qui a changé. C'est un trou qui restera si le travail en cours ne le traite pas (voir H3).

---

## 3. Espace admin : ce qui existe et ce qui est proposé

**Ce qui existe** (`F/app/admin.html`, `F/js/admin.js`, 1 858 lignes) : 11 sections, un seul rôle `ADMINISTRATEUR`, 69 routes admin, dont 15 sans écran. Le détail est dans `AUDIT_ADMIN_SECURITE.md` §1.

**Ce qui est proposé, et qui n'est pas construit** : 15 sections, 6 rôles (super-admin, support, modération, finance, experts, auditeur), double authentification obligatoire, validation par un second admin pour les actions sensibles, journal en ajout seul. Rien de tout cela n'existe dans le code.

### 3.1 Ce que l'admin actuel contrôle déjà dans « Préparation et experts »

| Besoin | Écran | Route | État |
|---|---|---|---|
| Examiner un expert en attente, approuver ou refuser avec motif | Bouton « Examiner et valider » (`admin.js:1383-1386`, modale `:1742-1790`) | `POST /admin/prep/trainers/{id}/verify` | Relié, mais **pas de file dédiée** : c'est un bouton dans la liste |
| Justificatifs de l'expert | Modale (`admin.js:1749`) | `GET /admin/prep/trainers/{id}/proofs` | Relié, mais **la consultation n'est pas journalisée** (`AUDIT_ADMIN` H8) |
| Packs d'un expert | `admin.js:1824` | `PUT /admin/prep/trainers/{id}/packs` | Relié, **sans maximum** |
| Réservations : statut, attribution, messages | `admin.js:1306-1340, 1544-1569` | `/admin/prep/reservations…` | Relié (voir D6 et D8) |
| Avis : masquer | `admin.js:1703-1718` | `/admin/prep/ratings` | Relié |
| Gains : marquer comme versé | `admin.js:1503-1535` | `/admin/prep/earnings` | Relié (même compte que la clôture, `AUDIT_ADMIN` H7) |
| Candidatures expert | `admin.js:1413-1490` | `/admin/prep/expert-applications` | Relié (table vide) |
| Tableau de bord des packs | — | `GET /admin/prep/packs/dashboard` | **API sans écran** |

### 3.2 Ce que le nouveau parcours experts et packs crée sans que l'admin puisse le contrôler

| # | Élément | Pourquoi il échappe à l'admin |
|---|---|---|
| A1 | **File « à traiter » pour les experts et les packs** | `AdminInsightsService` ne compte ni les experts en attente, ni les réservations payées sans expert, ni les refus d'expert, ni les gains dus |
| A2 | **Réglage de la limite de packs** (3 par défaut) | En cours. Aujourd'hui, il n'existe ni propriété, ni table de réglages, ni écran. Si c'est une propriété Spring, l'admin ne pourra pas la voir |
| A3 | **Packs choisis par l'expert lui-même** | Seule une ligne d'audit `EXPERT_PROFILE_UPDATED` est écrite, avec un détail vide (`ExpertService.java:674`). Il n'y a ni historique ni validation |
| A4 | **Examen des changements de profil** (bio motivante, photo) | Rien ne force un nouvel examen, et il n'existe aucune vue de modération du contenu |
| A5 | **Remboursement ou avoir sur un pack** | Aucune route « refund » dans tout le serveur. Une annulation par l'admin laisse la facture `PAYEE` (D8) |
| A6 | **Signalements d'un expert ou d'une réservation** | `POST /reports/reservations/{id}` et `/reports/experts/{id}/eligibility` existent, mais **aucun écran ni pour le candidat ni pour l'admin** |
| A7 | **Créneaux et horaires des experts** | L'admin ne les voit pas, et l'expert non plus pour les horaires hebdomadaires (O4) |
| A8 | **Comptes de démonstration** | Visibles par tous (synthèse, point 1). L'admin n'a ni voyant ni bouton pour couper le mode démo |

---

## 4. Facturation

| Point | Constat (base, 23 h 01) | État |
|---|---|---|
| Abonnements et packs dans la même table `billing_invoices` | Packs : `plan_code` `PACK_*`, `cycle=once`, `transaction_ref=PREP-…` | Relié |
| Packs payés depuis le nouvel écran | Factures 17, 30 et 31, avec les transactions 8, 9 et 10 (`provider=CARD`) ; derniers chiffres 1111 et 9012 | Relié |
| **Pack à 0 MAD** | La facture 31 (0 MAD) a la **transaction 10 `CARD`** sans derniers chiffres : une « carte » enregistrée pour un paiement qui n'a pas eu lieu | Incohérent (C3) |
| `plan_pack_credits` | 4 crédits `PERFORMANCE`, CV, période d'un an. Un seul est utilisé (le 2, réservation 19). Les crédits 1, 3 et 4 viennent des comptes de test 162, 174 et 182 | Relié (données de test à nettoyer) |
| **Payée sans transaction** | Abonnements : 12 `PAYEE` sur 16 (les factures **18 à 29 `HL-E2E-PACK3M-*`** ont été écrites directement par les tests, avec des dates antérieures) et 5 `REGLEE` sur 5 (données d'origine). Packs : **facture 16** | Déconnecté (connu, V039 phase 2) |
| Factures impayées | 14 et 15 (`NON_PAYEE`). `invoices.js` propose de les payer depuis les paramètres | Relié |
| Réservations de démonstration sans facture | 13 (les réservations 1 et 4 à 15) | Déconnecté (C2) |
| Scénario envoyé par le navigateur | `pay()` accepte `SUCCESS` ou `FAILURE` venant du client (`PrepService.java:327-330`), et le front envoie toujours `SUCCESS` (`candidate-prep.js:766`). Même chose pour les abonnements (`AUDIT_ADMIN` C1) | **Simulation acceptée**, à fermer avant la mise en ligne |
| Lien facture → réservation | Seulement par `transaction_ref`. `payment_transactions` n'a pas `reservation_id` non plus | Fragile (C1) |
| Références `SIM-` | Les 4 transactions `MOCK` et la réservation 1 (`SIM-PREP-…`) | Connu (`AUDIT_BASE` §4) |
| « Mes factures de packs » | `candidate-prep.js:832-856` filtre `plan` sur `PACK_` ; Paramètres, puis Formule, puis `invoices.js` (scope `mine`, toutes les factures) | Relié |

---

## 5. Badge « Pack : [nom] » dans la barre du haut

| Question | Réponse | Preuve |
|---|---|---|
| Pages qui le chargent | Toutes les pages qui appellent `App.mount` avec le rôle CANDIDAT : `mount()` appelle `refreshPackBadge()` (`app-shell.js:877`) et l'élément `#rc-packbadge` est créé pour les candidats (`:436`) | Relié |
| Version des fichiers | **Seule `candidate-prep.html` charge `app-shell.js?v=20261130pk` et `shell.css?v=20261130pk`.** Les 19 autres pages chargent `?v=20261130pro` et `shell.css?v=20261105c`. Un navigateur qui a déjà ces fichiers en cache n'affiche donc **ni le badge ni son style** | Partiel (B1), le correctif est annoncé comme en cours |
| Pack affiché | Le pack payé et non annulé le plus récent parmi ceux qui ne sont pas terminés, sinon le dernier payé (`app-shell.js:826-833`) | Relié |
| Pack payé sans expert, ou refusé par l'expert | **Affiché comme si de rien n'était** (aucun filtre sur `trainerId` ni sur l'acceptation) | Partiel (B2) |
| Mise à jour après paiement sans recharger | Oui sur la page des packs (`candidate-prep.js:785`). Sur les autres pages, seulement au prochain chargement. Le cache `sessionStorage` affiche d'abord l'ancienne valeur | Partiel |
| Pack annulé par l'admin | Il disparaît au rechargement, mais la facture reste `PAYEE` (D8) | Partiel |

---

## 6. Le reste du parcours, uniquement là où il se déconnecte

Ces points viennent des audits précédents et sont simplement rappelés.

- **37 routes sans écran** (`audit-endpoints.md` §4), dont : **tout le module de signalements** (7 routes), les promotions (7), les annonces externes (masquage, comptes), `/admin/prep/packs/dashboard`, `/prep/reservations/{id}/targets` (offres visées par la séance), et le calendrier de l'expert (`/trainer/calendar`, `weekly-hours`, `blocked-days`), plus la réponse à un avis. **Espace expert complet : en cours de construction**, ce qui couvrira normalement le calendrier et les réponses aux avis.
- **Aucun appel de l'interface vers une route inexistante** (`audit-endpoints.md` §2).
- **Candidatures** : l'historique du pipeline enregistre des libellés en français, et une candidature refusée reste à « Reçues » (`AUDIT_BASE` §5). Le refus « Autre » est enregistré sous `OTHER_CATALOG` au lieu de `REF06` (`AUDIT_ADMIN` M).
- **Formules** : ENTREPRISE est encore à 699/6990, ACCES et PREMIUM ont encore des crédits (vérifié à 23 h 02 dans `commercial_plans`), et le service de retrait ne s'exécute pas (`AUDIT_BASE` §2.2).
- **Crédits IA** : l'import de CV appelle l'IA sans consommer de crédit (`AUDIT_ADMIN` M).
- **Données de démonstration contraires aux règles** : 42 comptes `@hirelink.test`, des comptes remis en Pro à chaque démarrage, des experts de démonstration approuvés sans admin (`verifiedByUserId` vide, `PlanTestAccountsSeeder.java:300-308`), des réservations de démonstration sans facture (§1.3).
- **Recherche d'offres et performances, base de départ avant le travail en cours** : `job_offers` n'a que 7 index (création, département, organisation, premier publié, publié, recruteur, clé primaire) et **aucun index** sur le métier, le lieu, le contrat, le niveau ou le mode de travail. `/catalog/offers` est déjà paginé (`CatalogOfferController.java:59-60`), mais **pas `GET /applications/pipeline`** (`ApplicationController.java:49-51`). Aucune taille de pool Hikari n'est réglée, donc 10 connexions par défaut. Dans les experts, `calendar.bookable()` est appelé une fois par expert (`ExpertService.java:410`), soit un N+1 sur la grille. **En cours de construction (autre session).**

---

## 7. Points déconnectés, orphelins ou hors contrôle, par gravité

*Les points marqués « en cours » sont prévus par le travail actuel : à revérifier, pas des défauts pour l'instant.*

### Critique
| # | Point | Preuve |
|---|---|---|
| K1 | `/prep/demo-accounts` donne à tout compte connecté les mots de passe des experts et des comptes de test, qui s'affichent sur la page des packs | `PrepController.java:289-292` ; `PlanTestAccountsSeeder.java:183-201` ; `candidate-prep.js:166-175, 1001` ; `demo.enabled=true` (`application.properties:112`) |
| K2 | Paiement « SUCCESS » décidé par le navigateur, pour les packs et les abonnements | **Simulation acceptée**, à isoler avant la mise en ligne |

### Majeur
| # | Point | Preuve |
|---|---|---|
| D1 | Valeur par défaut `APPROVED` dans le modèle et la base | `Trainer.java:90-92` ; `information_schema` |
| D2 | L'expert choisit ses packs **et** ses domaines lui-même, sans maximum ni nouvel examen | `ExpertService.java:598-604, 664-673` ; `trainer.js:479-490`. **Maximum de 3 : en cours** |
| D3 | « HireLink choisit » : une demande payée sans expert n'est attribuée par personne, et personne n'est prévenu (réservations 18 et 19) | `PrepService.java:347-351` ; `AdminInsightsService` sans aucun compteur pour les packs. **Choix obligatoire : en cours.** S'il devient obligatoire seulement à l'écran, le serveur accepte toujours `trainerId` vide |
| D4 | Un refus de l'expert efface le choix du candidat sans le prévenir. La demande payée retourne dans une liste que l'admin doit consulter de lui-même, et la facture garde le nom de l'ancien expert | `PrepService.java:507-518` |
| D8 | Une annulation par l'admin d'un pack payé ne crée ni avoir ni remboursement et ne libère pas le crédit d'abonnement (`planCredits.release` n'est appelé que lors d'une annulation par le candidat, `:382`) | `PrepService.java:458-466` |
| H3 | Un profil approuvé modifié est en ligne tout de suite, sans aucune modération de la bio ni de la photo | `ExpertService.updateMe` |

### Élevé
| # | Point | Preuve |
|---|---|---|
| D6 | L'admin peut passer une séance à « terminée » sans acceptation ni séance passée, ce qui crée le gain, puis marquer ce gain comme versé | `PrepService.java:455-465` ; réservation 17 / gain 2 |
| D7 | L'expert n'est pas revérifié au moment du paiement | `PrepService.java:309-352` |
| C1 | Aucun lien structuré entre la facture et la réservation ou l'expert (texte de note seulement) | colonnes de `billing_invoices` et `payment_transactions` |
| A1 | Aucune file « à traiter » pour les experts en attente, les demandes sans expert, les refus et les gains dus | `AdminInsightsService` |
| A6 | Les signalements d'expert ou de réservation n'ont aucun écran | `audit-endpoints.md` §4 |
| B1 | Badge et style en cache sur 19 pages | versions `?v=` |

### Moyen
| # | Point | Preuve |
|---|---|---|
| O1 | La réservation 1 est rattachée à l'expert 1 sans compte, à 310 MAD au lieu de 299, avec `SIM-` | base |
| O2 | Les réservations de démonstration 4 à 15 sont payées sans facture ni gain | base |
| O3 | Les factures E2E 18 à 29 sont `PAYEE` sans transaction, plus les crédits 1, 3 et 4 | base |
| C3 | Un pack à 0 MAD est enregistré comme une transaction `CARD` | transaction 10 |
| O4 | Il y a 16 horaires hebdomadaires mais 0 créneau, et l'expert n'a aucun écran pour les horaires ou les jours bloqués. **Espace expert : en cours** | base ; `audit-endpoints` §4 |
| P1 | Les champs du profil sont affichés au candidat sans pouvoir être remplis par l'expert. **En cours** | §2.2 |
| P2 | L'expert n'a aucun écran pour répondre aux avis. **En cours** | route `/trainer/ratings/{id}/reply` |
| B2 | Le badge s'affiche pour un pack payé sans expert | `app-shell.js:826` |
| A2 | La limite de packs ne peut être ni vue ni réglée dans l'admin. **En cours** | — |
| S1 | Pipeline recruteur non paginé, pas d'index de recherche, N+1 sur la grille d'experts. **En cours (autre session)** | §6 |

---

## 8. Nouvelle vérification en fin d'audit (23 h 03 à 23 h 11)

Le backend a été modifié à 23 h 00 et relancé vers 23 h 03 et 23 h 04 (processus Java démarrés à 23:03:00 et 23:04:37). La migration **`V040__trainer_profile_and_expert_rules.sql`** est appliquée en base : nouvelles colonnes `interests`, `experience_summary` et `education`, valeur par défaut `PENDING`, et `expert_slots.pack_id`. **Le frontend n'a pas changé depuis 22 h 45.** À 23 h 11, la grille, l'aperçu avec suivant / précédent, le choix obligatoire, le formulaire complet, l'affichage « 2 / 3 » et l'espace expert complet **n'étaient pas encore déployés**. Rien n'avait changé non plus pour la recherche d'offres : toujours 7 index sur `job_offers` et pas de nouvelle migration d'index.

| Point du §7 | État à 23 h 11 | Preuve (code de 23 h 00) |
|---|---|---|
| D1, valeur par défaut `APPROVED` | **Corrigé** : `PENDING` dans Java et en base. `approve()` d'une candidature écrit explicitement `APPROVED`, `verifiedAt` et `verifiedBy`. `upsertTrainer` refuse de publier un expert non validé | `Trainer.java:101-102` ; `ExpertService.java:234-237` ; `PrepService.java:207-214` |
| Règle de visibilité | **Unifiée** dans `Trainer.isVisibleToCandidates()` (actif, publié, validé, pas en pause), utilisée par la liste, la fiche, la photo, la réservation **et l'attribution par l'admin** (qui exige maintenant aussi `published`) | `Trainer.java:180-184` ; `PrepService.java:266, 415-417` |
| D2, maximum de packs | **Contrôlé côté serveur** dans `replacePacks`, donc pour l'expert comme pour l'admin. `maxPacks` est renvoyé à l'expert et au candidat. L'admin ne peut plus inscrire un expert à un pack, seulement l'en retirer | `ExpertService.java:352-375` |
| A2, réglage de la limite | **Reste un trou** : `hirelink.experts.max-packs=3` est une propriété Spring (`application.properties:256`). L'admin ne peut ni la voir ni la changer, et il faut redémarrer pour la modifier. Si elle est abaissée, les experts existants qui la dépassent ne sont pas signalés | — |
| D2 / H3, ajout d'un pack ou changement de profil d'un expert approuvé | **Reste un trou** : l'expert peut encore changer `domains` et `packIds` lui-même, et le changement est en ligne tout de suite, sans nouvel examen. L'audit ne contient toujours pas le détail des champs changés | `ExpertService.updateMe` |
| Bio motivante | **Nettoyée côté serveur** (`plain()` retire les balises et les caractères de contrôle). La mise en forme se fait donc à l'écran à partir d'un texte brut, ce qui est sûr | `ExpertService.java:1003-1009` |
| Centres d'intérêt, parcours, formations | **API reliée** (`updateMe`, puis `publicProfile`). Formulaire et aperçu côté écran : **en cours** | `ExpertService.java:537-539, 684-707` |
| Pause de l'expert (`availability` ACTIVE, BUSY ou INACTIVE) | Nouveau. INACTIVE masque l'expert. ⚠ `verify(approve)` remet `status=ACTIVE` et annule donc une pause choisie par l'expert. Les réservations payées et en cours d'un expert en pause ne sont pas signalées à l'admin | `ExpertService.java:158-161` |
| Créneaux par pack | **Relié** : l'expert peut réserver un créneau à l'un de ses packs, et ce créneau est refusé pour un autre pack. Il reste un orphelin possible : un créneau rattaché à un pack que l'expert quitte ensuite reste en base, attaché à ce pack | `PrepScheduleService.java:76-91, 203-207` ; `ExpertCalendarService` |
| D3, « HireLink choisit » | **Inchangé** : le serveur accepte encore `trainerId` vide, et les réservations 18 et 19 n'ont toujours pas d'expert | `PrepController.java:149-158` |
| D4, refus de l'expert sans prévenir le candidat | Inchangé | `PrepService.trainerDecision` |
| D6, clôture par l'admin sans acceptation | Inchangé | `PrepService.setReservationStatus` |
| D7, expert non revérifié au paiement | Inchangé (`pay()` ne vérifie pas `isVisibleToCandidates`) | `PrepService.pay` |
| D8, annulation d'un pack payé sans avoir | Inchangé | — |
| K1, `/prep/demo-accounts` | Inchangé | — |
| B1, versions en cache du badge | Inchangé (frontend non modifié) | — |

**À revérifier quand le frontend sera déployé** : la grille n'affiche que des experts `isVisibleToCandidates` ayant ce pack ; le choix est obligatoire **aussi côté serveur** ; l'aperçu échappe bien `interests`, `experience` et `education` ; le compteur « n / max » vient de `maxPacks` envoyé par l'API et n'est pas écrit en dur ; et toutes les pages candidat utilisent la même version des fichiers.

---

## 9. Corrections proposées (rien n'est mis en œuvre)

1. **K1** : réserver `/prep/demo-accounts` au profil `local`, n'y renvoyer **jamais** de mot de passe, et retirer le bloc voir le fichier d'identifiants local (non versionné, non servi par l'application) de la page candidat. Couper `hirelink.demo.enabled` sur `realdb` (déjà proposé dans `AUDIT_ADMIN`).
2. **D1** : migration `V04x` avec `ALTER TABLE trainers ALTER verification_status SET DEFAULT 'PENDING'`, valeur par défaut Java à `"PENDING"`. `approve()` d'une candidature et `upsertTrainer` admin doivent écrire `APPROVED`, `verifiedAt` et `verifiedBy` explicitement.
3. **D2 et A2** : une table `app_settings` (clé `expert.max-packs`, valeur 3, modifiée par l'admin et journalisée), contrôlée **dans `replacePacks`**, donc à la fois pour l'expert et pour l'admin. L'expert ne doit plus changer `domains` lui-même. Ajouter un pack à un expert approuvé crée une demande `PENDING_PACK` que l'admin valide, et l'écran expert affiche « 2 / 3 ».
4. **D3** : choix d'expert **obligatoire côté serveur** (erreur 400 si `trainerId` est vide), ou bien attribution automatique au meilleur score qui a des créneaux libres. Dans les deux cas, prévenir l'admin et l'ajouter à la file « à traiter ».
5. **D4** : en cas de refus, prévenir le candidat (« Votre expert n'est pas disponible, choisissez-en un autre »), rouvrir pour lui l'étape de choix de l'expert, et garder la trace de l'expert initial (`declined_trainer_id`, `declined_at`).
6. **D6** : un passage à `COMPLETED` par l'admin exige `trainer_accepted_at`, une séance passée et un motif. Le versement d'un gain doit être fait par une autre personne (rôle finance de la proposition), sinon il faut au moins un motif et une confirmation.
7. **D7** : dans `pay()`, revérifier l'expert (`active`, `published`, `verified`, habilité sur le pack). S'il n'est plus valable, refuser avec 409 et demander un autre choix.
8. **D8 et A5** : ajouter `POST /admin/prep/reservations/{id}/refund` avec motif, qui crée un avoir (`cancels_invoice_id`, colonne déjà présente), libère le crédit d'abonnement, prévient le candidat et l'expert, et passe la transaction en `REFUNDED`.
9. **C1** : ajouter `reservation_id` et `trainer_id` (sans clé étrangère dure) à `billing_invoices`, ou une table de liaison, puis afficher l'expert sur le PDF depuis ces colonnes.
10. **C3** : pour un montant de 0, créer une transaction `provider=PLAN_CREDIT` et pas `CARD`.
11. **H3 et A3 / A4** : versionner le profil expert (`trainer_profile_revisions`). Une modification de la bio ou de la photo d'un expert approuvé passe par l'examen de l'admin (l'ancienne version reste en ligne en attendant). Écrire dans l'audit le détail des champs changés.
12. **A1** : ajouter à `GET /admin/overview` les compteurs « experts à vérifier », « demandes payées sans expert », « refus d'expert », « gains dus » et « profils modifiés à examiner », chacun cliquable.
13. **A6** : écran de signalements (candidat : « Signaler ce pack ou cet expert » ; admin : file de traitement), qui correspond à la section 5 de la proposition.
14. **B1 et B2** : passer toutes les pages candidat à la même version `?v=`, ou mieux, une seule constante de version. Le badge pourrait afficher « Pack : X · en attente d'expert » tant qu'aucun expert n'a accepté.
15. **O1 à O3** : à ajouter à la phase 2 de V039 (nettoyage des tests et de la démo), avec un nouveau comptage préalable : réservation 1, réservations 4 à 15 (factures de démonstration ou suppression), factures 18 à 29 et crédits 1, 3 et 4.
16. **Admin cible** : construire la proposition dans l'ordre déjà conseillé (`AUDIT_ADMIN` §4.3). Les points 3, 4, 6, 8, 11 et 12 ci-dessus en sont la partie « Packs, experts, justificatifs et versements » (section 10) et « Paiements et litiges » (section 9).
