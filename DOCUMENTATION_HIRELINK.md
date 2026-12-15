# Documentation HireLink

Document de synthèse de l’application HireLink (ATS pédagogique — ENSA Tétouan), mis à jour après la session de refonte admin, facturation, sources externes et profil candidat (novembre 2026).

---

## 1. Vue d’ensemble

HireLink est une application web de recrutement qui réunit trois espaces :

| Rôle plateforme | Espace | Entrée typique |
|-----------------|--------|----------------|
| `CANDIDAT` | Recherche d’offres, profil / CV, candidatures | `frontend/app/candidate*.html` |
| `RECRUTEUR` | Offres, pipeline, équipe, facturation org | `frontend/app/recruiter*.html` |
| `ADMINISTRATEUR` | Supervision, facturation, journaux, réglages | `frontend/app/admin.html` |

Architecture locale habituelle :

```
Frontend HTML/CSS/JS   ?  http://127.0.0.1:5500
API Spring Boot        ?  http://127.0.0.1:8081/api/v1
MariaDB / MySQL        ?  127.0.0.1:3306  (base `hirelink`)
```

Scripts utiles : `scripts/LANCER-BACKEND.bat`, `scripts/LANCER-FRONTEND.bat`, `scripts/ARRETER-HIRELINK.bat`, `scripts/INSTALL-DB.bat`, `database/apply-migrations.ps1`.

---

## 2. Stack technique

| Couche | Techno |
|--------|--------|
| Backend | Spring Boot 3.x · Java 21+ · Maven · Spring Security · JPA/Hibernate |
| API | REST JSON sous `/api/v1` |
| Base | MariaDB / MySQL (XAMPP en local) — schéma appliqué via scripts SQL manuels style Flyway (`database/migrations/V00x__*.sql`, runner `apply-migrations.ps1`) |
| Frontend | HTML / CSS / JavaScript « vanilla » (pas de React/Vue) · shell partagé `frontend/js/app-shell.js` |
| Auth | JWT (access + refresh) · sessions · MFA / OTP selon configuration · CORS vers `:5500` |
| Runtime local fréquent | Fat JAR `backend/runtime/hirelink-8081.jar` + `backend/application-cutover-runtime.properties` (profil `realdb`) |

Points d’attention :

- `spring.jpa.hibernate.ddl-auto` peut être `validate` ou `update` selon le profil ; les migrations SQL restent la source de vérité pour les évolutions structurantes.
- Le seed de démo (`hirelink.seed.*`) est souvent **désactivé** sur la base réelle locale pour ne pas écraser les données.
- Captcha et SMTP sont optionnels selon la config. L'écran de paiement est un paiement par carte ; aucun débit bancaire n'est effectué tant qu'un prestataire n'est pas branché.

---

## 3. Authentification et sécurité

- Inscription / connexion : `POST /api/v1/auth/...` (login, refresh, logout).
- Le frontend stocke la session (jeton + rôle) et `app-guard.js` / `HireLinkAPI.requireAuth` protègent les pages par rôle.
- Double authentification et sécurité compte : page `security.html`.
- Journal d’audit admin : connexions et opérations sensibles (`/admin/audit`), export CSV possible.
- Journal des e-mails : historique d’envoi (`/admin/emails`) — contenu confidentiel (codes) non conservé.
- CORS : origines frontend autorisées (ex. `http://127.0.0.1:5500`).

Rôles **organisation** (espace recruteur), distincts du rôle plateforme :

- `OWNER` ? affiché « Créateur »
- `RECRUTEUR`
- `HIRING_MANAGER` ? « Accès limité »

---

## 4. Parcours candidat

### 4.1 Profil et CV

- Profil : identité, contacts, compétences, expériences, formations, langues, préférences (métiers, lieu, contrats).
- Progression profil calculée côté serveur (`POST /api/v1/me/progress`) avec une formule unique (identité, téléphone, lieu, CV, expérience, formation, compétences, langues, préférences).
- **Import CV** : PDF texte sélectionnable ou DOCX ; images / scans refusés. L’import propose un brouillon à valider — rien n’est persisté sans confirmation.
- **Saisie manuelle** : édition section par section du profil.
- **Remplacement / suppression du CV** : le candidat peut remplacer le fichier CV ou le retirer ; le profil et le score de progression se mettent à jour en conséquence (logique côté `candidate-profile` + API compte / médias).

### 4.2 Recherche d’offres

Deux mécanismes **distincts** (voir §7) :

1. **Offres HireLink** (internes) + **catalogue importé** (`external_job_offers`) — stockées en base.
2. **Recherche instantanée (live)** — interrogation à la volée de sites publics ; rien n’est stocké ; le candidat postule sur le site d’origine.

Compatibilité : score indicatif (compétences, langues, expérience, formation, contrat, lieu) pour tri et explication — **jamais** une décision automatique d’embauche.

### 4.3 Candidatures et suivi

- Postuler via Offre (lecture) -> CV -> Lettre -> Votre situation -> Questions de l'offre le cas échéant -> Envoi. Suivre les statuts et les étapes personnalisées du pipeline (`SUBMITTED`, `SCREENING`, `SHORTLISTED`, `INTERVIEW`, `REJECTED`, `WITHDRAWN`, et étapes ajoutées).
- Notifications, entretiens, organisations suivies, alertes.

---

## 5. Parcours recruteur / organisation

- **Offres** : créer, publier, dépublier, clôturer, archiver, dupliquer ; états lisibles partagés avec l’admin (`En ligne`, `Suspendue`, `Hors ligne`, etc.).
- **Pipeline / dossier** : transitions de statut contrôlées par le serveur, motifs de refus, notes, entretiens, agenda.
- **Équipe** : invitations, rôles org, fiche entreprise, vérification e-mail professionnel (badge).
- **Assistant IA** : crédits selon formule ; échecs IA non décomptés.
- **Facturation** : le Créateur (`OWNER`) souscrit / paie ; factures PDF ; écran de paiement par carte, sans conservation du numéro complet ni du cryptogramme. Formules entreprise : Gratuit (ESSENTIEL, 1 siège) et HireLink Pro (PROFESSIONNEL, 5 sièges). Formules candidat : Gratuit et Pro (PERFORMANCE). Score de compatibilité réservé au Pro.

---

## 6. Parcours administrateur (refonte récente)

### 6.1 Sidebar (`app-shell.js` — rôle `ADMINISTRATEUR`)

Libellés exacts :

| Label | Hash |
|-------|------|
| Aperçu | `#dash` |
| Utilisateurs | `#users` |
| Entreprises | `#orgs` |
| Offres | `#offers` |
| Candidatures | `#apps` |
| Facturation | `#billing` |
| Journaux | `#logs` |
| Réglages | `#settings` |

**Retiré du menu** (plus de top-level) : support, référentiel / catalogue, sources externes isolées, audit et e-mails séparés, entrée « Mon compte » dans la nav (reste dans le menu profil).

Aliases conservés pour les anciens liens : `plans` ? billing, `audit`/`emails` ? logs, `external` ? settings. Les vues `#support` et `#catalog` peuvent encore exister en HTML caché mais hors navigation.

Badges de nav (`badgeKey` + `HireLinkApp.setNavBadges`) : utilisateurs inactifs, offres suspendues, factures non payées, e-mails en échec.

Chrome admin : identité en topbar (`#adm-top-identity`) + déconnexion ; carte compte en bas de sidebar.

### 6.2 Vues principales (`admin.html` / `admin.js`)

- **Aperçu** : KPI, revenu par formule, donuts de plans, histogramme d’inscriptions (semaine/mois), encaissements sur 12 mois (`#dash-revenue-time` calculé client depuis factures `PAYEE`), file « À traiter », recherche transversale.
- **Utilisateurs / Entreprises / Offres** : listes filtrables + actions (désactiver, vérifier, suspendre…).
- **Candidatures** : `GET /admin/charts` (`applicationsByStatus`) + top offres par nombre de candidatures.
- **Facturation** : segments **Formules | Factures | Conso IA** — plus de panneau « Paiements en attente ».
- **Journaux** : sous-onglets Audit | E-mails.
- **Réglages** : liens Mon compte / Sécurité, blurb fournisseurs IA, **sources de recherche** (cartes live vs import).

### 6.3 Facturation — modèle de statuts

Statuts **courants** exposés / utilisés :

| Statut | Signification |
|--------|----------------|
| `NON_PAYEE` | À régler (legacy `EMISE` ? `NON_PAYEE`) |
| `PAYEE` | Réglée (legacy `REGLEE`, `OFFERTE` ? `PAYEE`) |

**Retiré du produit** (plus de filtre UI, plus de labels PDF dédiés, plus de branche métier) : `ANNULEE`, `AVOIR`, et le filtre UI « Paiements en attente ».

- Colonne `billing_invoices.status` **conservée** ; d’éventuelles anciennes lignes `ANNULEE`/`AVOIR` restent en base.
- `BillingInvoice.canonicalStatus()` ne mappe plus que PAYEE / NON_PAYEE (+ legacy EMISE/REGLEE/OFFERTE).
- `payable()` n’autorise que les lignes dont le statut brut est `NON_PAYEE` ou `EMISE` (montant TTC > 0) — les anciennes lignes annulées / avoir ne redeviennent pas payables.
- Filtres admin factures : Toutes | Non payées | Payées.

### 6.4 Réglages — sources externes (cartes)

Deux cartes contrastées dans `#view-settings` (`loadExternal()`) :

| Carte | Rôle |
|-------|------|
| **Recherche instantanée** | Live web : résultats éphémères, non stockés |
| **Offres importées** | Catalogue synchronisé stocké en base |

Sous **Offres importées**, liste des sources **activées** (puces) tirée de `GET /api/v1/admin/external-offers/status` ? `sources[]` avec `enabled === true` et `kind` hors `web-search` / `web-fallback` (ex. Remote OK, Greenhouse, Lever, Ashby).

Tableau « Sources configurées » : détail de chaque source (rôle live vs import).

---

## 7. Pipelines d’offres externes

### 7.1 Recherche instantanée (live)

- Config : `hirelink.web-search.enabled` (+ providers Remotive, Arbeitnow, Remote OK web, WWR, Jooble…).
- Déclenchée à la recherche candidat ; **aucun** stockage durable des résultats.
- Affichée côté admin comme « Recherche instantanée » (`webDirectSearch` dans le status admin).

### 7.2 Import catalogue (sync ~6 h)

- Config typique (`application-cutover-runtime.properties`) :
  - `hirelink.external-jobs.sync-enabled=true`
  - `hirelink.external-jobs.sync-interval-ms=21600000` (6 h)
  - `startup-sync=true`
  - sources : Remote OK, Greenhouse, Lever, Ashby (flags `*.enabled`)
- Persistance : table `external_job_offers` (+ runs `external_sync_runs`).
- Ordonnancement : `ExternalJobSyncFacade` / jobs planifiés ATS ; import snapshot par source.
- Les offres importées enrichissent la recherche candidat **en plus** des offres HireLink internes ; le candidat qui clique une offre externe part vers l’URL d’origine.

---

## 8. Facturation et plans (rappel)

- Catalogues de formules (entreprise / candidat) : prix MAD, crédits IA, features.
- Souscription, facture, paiement par carte, activation des droits (`rightsApplied`).
- Admin : édition des plans, consultation des factures PDF, conso IA du mois.
- Espace utilisateur : `frontend/js/invoices.js` (libellés NON_PAYEE / PAYEE + legacy).

---

## 9. Structure frontend utile

| Fichier | Rôle |
|---------|------|
| `frontend/js/app-shell.js` | Sidebar, topbar, session, badges, logout |
| `frontend/js/admin.js` | Toute la logique admin SPA (hash views) |
| `frontend/js/api.js` | Client HTTP + auth |
| `frontend/css/admin.css` | Styles admin (KPI, cartes sources, chrome) |
| `frontend/app/admin.html` | Markup des vues admin |

Cache-bust : query `?v=…` sur CSS/JS admin.

---

## 10. Structure backend utile

| Zone | Contenu |
|------|---------|
| `controller/AdminController` | Stats, charts, users, orgs, offers, overview… |
| `controller/ExternalJobAdminController` | Status sources, sync boards, importCatalog / webDirectSearch |
| `model/BillingInvoice` | canonicalStatus / payable |
| `service/PaymentService` | Paiement par carte (aucun débit bancaire tant qu'un prestataire n'est pas branché), garde déjà-payée / non payable |
| `service/ExternalSourceCatalog` | Registre des sources (labels, kinds, flags) |
| `database/migrations/` | Scripts SQL versionnés (V000…) |

---

## 11. Lancer / arrêter en local

1. **MySQL** (XAMPP) : service MySQL écoute `3306`, base `hirelink`.
2. **Backend** : port `8081` — soit `scripts/LANCER-BACKEND.bat` (Maven `spring-boot:run`), soit fat JAR runtime + propriétés cutover / profil `realdb`.
3. **Frontend** : `scripts/LANCER-FRONTEND.bat` ? `python -m http.server 5500` dans `frontend/`.
4. **Arrêt** : `scripts/ARRETER-HIRELINK.bat` (tue uniquement les PID qui écoutent 8081 et 5500).

Santé API : `GET http://127.0.0.1:8081/api/v1/health`.

---

## 12. Décisions récentes (session)

1. Admin sans référentiel / support en sidebar ; journaux et réglages regroupés.
2. Facturation à deux statuts métier uniquement (`NON_PAYEE` / `PAYEE`) ; suppression UI « Paiements en attente », `ANNULEE`, `AVOIR`.
3. Cartes réglages : **Recherche instantanée** vs **Offres importées** + liste des imports actifs.
4. Sync externe réactivée (intervalle 12 h) en parallèle du live web search.
5. Données DB existantes non migrées de force pour les anciens statuts de facture.

---

## 13. Hors périmètre / limites

- Le paiement n’est pas un PSP réel en configuration pédagogique (scénarios SUCCESS/FAILURE).
- SMTP / OTP console dépendent de la config locale.
- Les pages support candidat/recruteur publiques ne sont pas le panneau admin (volontairement hors nav admin).
- Ce document complète `README.md` : privilégier le code et `application-*.properties` en cas d’écart.

---

*Dernière mise à jour : 24 novembre 2026.*
