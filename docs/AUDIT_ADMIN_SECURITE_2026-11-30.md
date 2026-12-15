> **État au 30/11/2026, certaines parties peuvent être dépassées.** Ce document est un instantané. Les formules, rôles et parcours en vigueur sont décrits dans `docs/FORMULES_GRATUIT_PRO_2026-11-30.md`, `docs/ACTEURS_FONCTIONNALITES_REGLES.md` et le README.

# HireLink : audit de l'espace admin et de la sécurité

*Audit en lecture seule du 30/11/2026 (22 h 30–23 h 45, heure de Casablanca, UTC+0). Aucun fichier du dépôt, aucune configuration et aucune donnée n'ont été modifiés. Les sources ont été lues sur une copie, et la base `hirelink` n'a été interrogée qu'avec des SELECT. D'autres corrections étaient en cours pendant l'audit : les numéros de ligne correspondent au code tel qu'il était à 22 h 40.*

Chemins abrégés utilisés dans ce document :
- `B/` = `backend/src/main/java/ma/ensat/hirelink/`
- `R/` = `backend/src/main/resources/`
- `F/` = `frontend/`

---

## 0. Synthèse

- **L'espace admin compte 11 sections** dans `F/app/admin.html` : Aperçu, Entreprises, Utilisateurs, Support, Valeurs proposées, Offres, Candidatures, Préparation & experts (6 onglets), Abonnements & factures, Journaux (Audit / E-mails) et Réglages.
- **69 routes sont réservées à l'admin** : 67 sous `/api/v1/admin/**`, plus `POST /catalog/reindex` et `POST /external-offers/sync`. Sur les 297 routes de l'API, l'interface admin en utilise 54. **15 n'ont aucun écran** : promotions (7), signalements (2), annonces externes (3 + 1 synchronisation), réindexation du catalogue et `/admin/stats`.
- **La base technique est solide.** Le JWT est vérifié (émetteur, audience et typ contrôlés). Le compte et la session sont revérifiés à chaque requête. Les fichiers déposés sont contrôlés par leur contenu réel et protégés contre la sortie de dossier. Le montant est fixé par le serveur, chaque paiement porte une clé unique, les crédits IA sont réservés sous verrou, et les motifs de refus inactifs sont rejetés.
- **Les deux risques critiques :**
  1. **Le paiement est simulé.** C'est le navigateur qui annonce « SUCCESS », et le serveur le croit. Cette simulation est aussi active avec le profil `prod`.
  2. **Le compte admin est faible.** Il n'y en a qu'un. Son mot de passe est écrit dans 6 documents et n'a jamais été changé. La double authentification est désactivée, et il peut se connecter avec un simple code reçu par e-mail.

---

## 1. Inventaire de l'espace admin actuel

### 1.1 Sections de l'interface (`F/app/admin.html`, `F/js/admin.js`, 1 858 lignes)

| # | Section (id) | Ce qu'elle affiche | Routes appelées | Actions |
|---|---|---|---|---|
| 1 | Aperçu (`view-dash`) | Revenu mensuel par formule, répartition des formules, inscriptions, encaissements, « À traiter », recherche transversale | `GET /admin/overview?granularity=`, `GET /admin/search?q=` | Lecture seule |
| 2 | Entreprises (`view-orgs`) | Liste, fiche, membres, badge | `GET /admin/organizations`, `GET /admin/organizations/{id}`, `PATCH /admin/organizations/{id}` (`verified:false`), `voir le fichier d'identifiants local (non versionné, non servi par l'application) …/{id}/recheck`, `PATCH …/{id}/active`, `DELETE …/{id}` | Retirer le badge, relancer la vérification, désactiver ou réactiver, retirer (avec confirmation) |
| 3 | Utilisateurs (`view-users`) | Tous les comptes : rôle, état, entreprise | `GET /admin/users`, `PATCH /admin/users/{id}/active` | Activer ou désactiver uniquement |
| 4 | Support (`view-support`) | Demandes de contact | `GET /admin/support?page=`, `PATCH /admin/support/{id}` | Passer en « traité » |
| 5 | Valeurs proposées (`view-catalog`) | Termes soumis par les utilisateurs | `GET /admin/catalog-terms`, `PATCH /admin/catalog-terms/{id}` | Accepter ou refuser |
| 6 | Offres (`view-offers`) | Offres de la plateforme | `GET /admin/offers`, `POST /admin/offers/{id}/suspend` (avec motif), `…/restore`, `…/unpublish` | Suspendre, rétablir, dépublier |
| 7 | Candidatures (`view-apps`) | Nombre par statut, offres les plus sollicitées | `GET /admin/charts` | Lecture seule (aucun accès au détail) |
| 8 | Préparation & experts (`view-prep`) | Onglets Réservations, Packs, Candidatures experts, Experts, Gains, Avis | `/admin/prep/reservations` (+ `/{id}/status`, `/{id}/assign`, `/{id}/messages`), `/admin/prep/packs` (POST, PATCH), `/admin/prep/expert-applications` (+ `/approve`, `/reject`, `/proof`), `/admin/prep/trainers` (POST, PATCH, `/proofs`, `/verify`, `/invite`, `/packs`), `/admin/prep/earnings` (+ `/paid`), `/admin/prep/ratings` (PATCH), `/admin/prep/notify` | Gestion complète des packs et des experts |
| 9 | Abonnements & factures (`view-billing`) | Formules, factures, vues sponsorisées Pro, abonnés Pro candidat, consommation IA du mois | `GET /admin/plans`, `PATCH /admin/plans/{code}`, `GET /admin/invoices`, `GET /admin/invoices/{id}/pdf`, `GET /admin/pro-usage`, `GET /admin/ai-usage` | Modifier le prix, les crédits et le libellé d'une formule |
| 10 | Journaux (`view-logs`) | Audit filtrable et exportable en CSV ; e-mails système | `GET /admin/audit`, `GET /admin/audit/export`, `GET /admin/emails`, `GET /admin/emails/{id}` | Lecture, export |
| 11 | Réglages (`view-settings`) | Compte admin, fournisseurs IA, sources de recherche externes | `GET /admin/external-offers/status` (+ routes `/account/*` du compte) | Lecture (la synchronisation n'est pas proposée) |

### 1.2 Routes de l'API admin (69)

| Contrôleur | Méthode et chemin | Rôle | Écran ? |
|---|---|---|---|
| AdminController | GET `/admin/stats` | Compteurs bruts | **Non** |
| | GET `/admin/charts` | Candidatures par statut | Oui |
| | GET `/admin/overview` | Tableau de bord des revenus | Oui |
| | GET `/admin/users` | Tous les comptes, **sans pagination** (`findAll`, l.156) | Oui |
| | PATCH `/admin/users/{id}/active` | Suspendre ou réactiver, révoque les sessions | Oui |
| | GET `/admin/audit` · GET `/admin/audit/export` | Journal, CSV de 2 000 lignes | Oui |
| | GET `/admin/organizations`, GET `/{id}`, PATCH `/{id}`, POST `/{id}/recheck`, PATCH `/{id}/active`, DELETE `/{id}` | Entreprises | Oui |
| | GET `/admin/invoices`, GET `/admin/invoices/{id}/pdf` | Factures | Oui |
| | GET `/admin/offers`, POST `/{id}/suspend`, `/restore`, `/unpublish` | Modération des offres | Oui |
| | GET `/admin/search` | Recherche transversale | Oui |
| | GET `/admin/plans` · PATCH `/admin/plans/{code}` | Catalogue des formules | Oui |
| | GET `/admin/pro-usage` · GET `/admin/ai-usage` | Usage des abonnés Pro et de l'IA | Oui |
| AdminBillingPromotionController | GET `/admin/promotions`, GET `/history`, GET `/preview`, POST, PATCH `/{id}`, POST `/{id}/activate`, POST `/{id}/deactivate` | Codes promotion | **Non (7)** |
| AdminEmailController | GET `/admin/emails`, GET `/admin/emails/{id}` | Journal des e-mails, lecture du contenu | Oui |
| AdminPrepController | 25 routes `/admin/prep/**` (réservations, packs, experts, justificatifs, candidatures experts, gains, avis, notification) | Accompagnement | Oui |
| CatalogTermAdminController | GET `/admin/catalog-terms`, PATCH `/{id}` | Modération du vocabulaire | Oui |
| ExternalJobAdminController | GET `/admin/external-offers/status` | État des sources | Oui |
| | GET `/boards`, POST `/boards/{provider}/{boardKey}/sync`, POST `/{publicId}/hide` | Annonces externes | **Non (3)** |
| ReportController | GET `/admin/reports`, PATCH `/admin/reports/{id}` | **Signalements** d'offres et d'experts | **Non (2)** |
| SupportController | GET `/admin/support`, PATCH `/{id}` | Support | Oui |
| CatalogOfferController | POST `/catalog/reindex` (`hasRole ADMIN`) | Réindexation | **Non** |
| ExternalJobController | POST `/external-offers/sync` (`hasRole ADMIN`) | Synchronisation | **Non** |

### 1.3 Écarts entre l'écran et le serveur

**Routes sans écran.** Les promotions, les **signalements** (le recruteur peut rejeter des signalements, mais l'admin ne les voit pas dans la console), le masquage d'une annonce externe, la synchronisation et la réindexation n'ont aucun écran. Les signalements ne sont donc traités par personne.

**Actions de l'écran dont le contrôle serveur est faible**
- **Modifier une formule** (`PATCH /admin/plans/{code}`) : n'importe quel code est accepté, même une formule retirée (ACCES, PREMIUM, ENTREPRISE). Le prix peut être mis à 0 et les crédits n'ont pas de plafond. **Aucune ligne d'audit** n'est écrite (`B/service/BillingCatalogService.java:68-88`).
- **Suspendre un utilisateur** : aucun motif n'est demandé. Un admin peut suspendre un autre admin, seul l'auto-blocage est interdit (`AdminController.java:177-201`).
- **Statut d'une réservation** : l'admin peut passer une séance en `COMPLETED`, ce qui crée le gain de l'expert (`PrepService.java:442-465`). Le même compte peut ensuite marquer ce gain « versé » (`PrepEarningService.java:101-111`). Aucune séparation des droits.
- **Support et vocabulaire** : les changements de statut ne sont pas journalisés.
- **Contenu des e-mails** : la lecture d'un e-mail (`AdminEmailController.java:84`) n'est pas journalisée, alors qu'il s'agit de données personnelles.

---

## 2. Revue de sécurité (classée par gravité)

Échelle utilisée : **Critique**, **Majeur**, **Élevé**, **Moyen**, **Faible**.

### Critique

**C1. Paiement simulé : le navigateur décide que le paiement a réussi**
- **Preuves.**
  - `B/service/MockPaymentProvider.java:11-23` : `@Component` sans condition de profil. `scenario == "SUCCESS"` donne un paiement réussi.
  - `B/service/PaymentService.java:167-229` : le `scenario` vient du corps de la requête (l.170). Si c'est un succès, la facture passe à `PAYEE` et le Pro est accordé (`grant`, l.229).
  - `B/service/PrepService.java:309-341` : même logique pour les packs. La réservation passe à `PAID` puis `CONFIRMED`, et une facture pack et une transaction sont écrites.
- **Condition d'exploitation.** Tout compte connecté qui doit la facture appelle directement `POST /billing/payments` ou `POST /prep/reservations/{id}/pay` avec `scenario=SUCCESS`, sans carte. Il obtient le Pro (500 crédits IA pour un candidat, 400 + 5 par semaine pour un recruteur, vues sponsorisées) ou un pack expert.
- **Effet en chaîne.** Trois factures mensuelles « payées » ainsi déclenchent le pack offert « après 3 mois » (voir M5). L'expert est payé (gain) sur une séance jamais encaissée.
- **En base.** 18 factures sont `PAYEE` ou `REGLEE` sans aucune transaction. 4 transactions sont `MOCK/SUCCESS`.
- **Correction recommandée.**
  - Activer `MockPaymentProvider` seulement avec `@Profile("!prod")` et `hirelink.payments.mock=true`, et refuser le démarrage en `prod` s'il est actif.
  - Brancher un vrai prestataire (CMI, Stripe, PayZone). Le statut doit venir uniquement du **webhook signé** du prestataire, jamais du navigateur. Supprimer `scenario` de l'API publique.
  - Écran « Paiements » : rapprocher prestataire et factures, signaler toute facture payée sans transaction.

**C2. Compte administrateur unique et faible**
- **Preuves.**
  - La base contient un seul `ADMINISTRATEUR` : `admin@hirelink.ma`, `mfa_enabled=0`, `password_changed_at=NULL`, **139 sessions non révoquées**.
  - Le mot de passe voir le fichier d'identifiants local (non versionné, non servi par l'application) figure dans `docs/GUIDE_INSTALLATION_ET_TEST.md:149`, `docs/TESTS_PRESENTATION.md:73`, `docs/ADMIN_MFA_DEMO.md:17`, `docs/HIRELINK_PROFESSOR_TEST_PLAN.md:13`, `docs/HIRELINK_GITHUB_DELIVERY_AUDIT.md:141` et `docs/REPONSE_ORALE_SEANCE3_SEANCE4.md:62`. Je ne l'ai pas essayé : comme il n'a jamais été changé, il est probablement toujours valable.
  - `R/application.properties:54` : `admin-mfa-token` vaut `false` par défaut. `B/service/AuthService.java:397-403` ne demande la double authentification que si elle est déjà activée ou imposée.
  - La connexion par code e-mail (`/auth/verify-login-otp`) suit le même chemin (`complete()`). Elle ouvre donc l'admin **avec le seul code e-mail**.
- **Condition d'exploitation.** Il suffit de connaître le mot de passe (public dans les docs), de contrôler la boîte `admin@hirelink.ma`, ou de lire les journaux où les codes apparaissent (voir M3).
- **Correction recommandée.**
  - Changer le mot de passe et retirer les identifiants des docs.
  - Imposer la double authentification à l'admin, même en local, et interdire la connexion par code e-mail pour ce rôle (passkey ou TOTP obligatoire).
  - Révoquer les sessions.
  - Créer au moins 2 admins nominatifs avec des rôles séparés (voir §4).

### Majeur

**M1. Badge « entreprise vérifiée » trop facile à obtenir**
- **Preuves.** `B/service/CompanyVerificationService.java:80-120` vérifie seulement que l'adresse e-mail n'est pas un webmail gratuit (`isCorporateEmail`). Il n'y a aucun lien entre le domaine et le nom, l'ICE ou le site déclaré. Un ICE de format valide suffit, et le contrôle de similarité ne porte que sur d'autres comptes. Côté admin, on peut seulement **retirer** un badge, pas l'accorder ni exiger une revue (`AdminController.java:216-222`).
- **Condition d'exploitation.** Quelqu'un qui possède `x@nimporte-quel-domaine.com` crée « Maroc Telecom » ou « OCP ». Il obtient le badge et peut publier des offres-pièges : collecte de CV, faux recrutements.
- **Correction recommandée.**
  - Comparer le domaine de l'e-mail au site et au registre ICE, avec des listes de domaines suspects.
  - Pour les noms connus, ou si le domaine ne correspond pas, envoyer la demande dans une **file de vérification manuelle** : `PENDING_REVIEW`, pièces justificatives, décision de l'admin avec motif.

**M2. Mode démo actif sur la vraie base**
- **Preuves.**
  - `R/application.properties:112` : `hirelink.demo.enabled=true`, hérité par le profil `realdb`, qui ne le surcharge pas.
  - `B/config/PlanTestAccountsSeeder.java:57-58` : mots de passe codés en dur dans le seeder (voir le fichier d'identifiants local, non versionné, non servi par l'application). Les formules de test sont remises en Pro à chaque démarrage.
  - La base `hirelink` compte 42 comptes `@hirelink.test`.
- **Condition d'exploitation.** Toute personne qui a lu le code ou les docs se connecte en Pro ou en expert sur la vraie base. Le Pro gratuit est réinitialisé à chaque redémarrage.
- **Correction recommandée.**
  - Mettre `demo.enabled=false` par défaut, ne l'activer que dans un profil `demo` séparé, et refuser `demo` avec `realdb` ou `prod`.
  - Ajouter un écran « Mode démo » qui affiche l'état et permet de purger ces comptes.

**M3. Codes et secrets en clair dans les journaux**
- **Preuves.**
  - Le processus actuel tourne avec `-Dhirelink.otp.log-to-console=true -Dhirelink.swagger.enabled=true` (ligne de commande du `java.exe`).
  - `e2e/live-results/backend-v3.log` contient **89 lignes de codes ou réinitialisations**, du voir le fichier d'identifiants local (non versionné, non servi par l'application) `OtpService : HireLink OTP [REGISTER] pour … <code>`.
  - On trouve aussi des fichiers `hs_err_pid*.log` et `replay_pid22148.log` (977 Ko) à la racine.
- **Condition d'exploitation.** Quiconque lit ces fichiers ou la console récupère des codes de connexion valables 15 minutes, y compris pour l'admin (voir C2).
- **Correction recommandée.**
  - Ne jamais journaliser un code, même en développement : utiliser une boîte de test locale (MailHog) à la place.
  - Purger les journaux existants et faire tourner les fichiers.

**M4. Prix et crédits modifiables sans garde-fou ni trace**
- **Preuves.** `AdminController.java:631` → `BillingCatalogService.update` (l.68-88) : prix ≥ 0, crédits ≥ 0 sans plafond, n'importe quel code de formule. **Aucun `audit.ok`.** Pas de motif, pas de prévisualisation de l'effet sur les abonnés, pas de date d'effet.
- **Condition d'exploitation.** Il suffit d'un admin compromis ou d'une erreur de saisie. Par exemple, Pro recruteur à 0 MAD : la facture vaut 0, « Formule gratuite : aucun paiement ». Autre exemple : 1 000 000 crédits. Rien n'en garde la trace.
- **Correction recommandée.**
  - Versionner les tarifs : une nouvelle ligne avec sa date d'effet, l'ancienne restant immuable.
  - Exiger un motif, une double validation (proposition puis approbation par un second admin) et une ligne d'audit avant/après.
  - Fixer des bornes : prix minimal pour une formule payante, plafond de crédits.
  - Rendre les formules retirées non modifiables.

### Élevé

**E1. Aucune séparation des droits entre admins**
- **Preuves.** Le rôle `ADMINISTRATEUR` est unique (`B/model/Role.java`). Le même compte peut :
  - clôturer une séance, ce qui crée le gain de l'expert (`PrepService.java:465`), puis marquer ce gain versé (`PrepEarningService.java:101`) ;
  - créer un expert, l'approuver et lui attribuer des réservations ;
  - agir sur n'importe quelle candidature (`ApplicationService.java:430`, `if ADMINISTRATEUR return`).
- **Correction recommandée.** Créer des sous-rôles (voir §4.1). Appliquer le principe « 4 yeux » aux versements, aux prix et à la suppression d'une entreprise. Retirer à l'admin l'action sur le parcours de recrutement, ou la limiter à un mode « assistance » journalisé avec motif.

**E2. Journal d'audit incomplet et modifiable**
- **Preuves.**
  - `B/service/RetentionService.java:30,57` purge l'audit après 365 jours. `B/repository/AuditLogRepository.java:47-48` contient une requête `delete`.
  - Aucun chaînage ni empreinte : une ligne peut être modifiée en base sans que cela se voie.
  - Actions non journalisées : changement de tarif, statut du support, revue du vocabulaire, lecture du contenu d'un e-mail, consultation d'un justificatif expert, export du journal lui-même. Les promotions ont leur propre table d'événements, hors du journal central.
  - Dans la base, les actions admin journalisées se limitent à 13 tokens, dont 104 `LOGIN_SUCCESS`.
- **Correction recommandée.**
  - Journal en ajout seul : interdire `UPDATE` et `DELETE` au compte applicatif sur `audit_logs`.
  - Chaîner les lignes par empreinte (`hash = SHA-256(ligne + hash précédent)`), avec vérification quotidienne.
  - Conserver 5 ans pour l'argent et la sécurité, avec archivage plutôt que suppression.
  - Journaliser **toute** lecture de données sensibles (e-mails, CV, justificatifs, export).

**E3. Swagger et `/api-docs` ouverts sans connexion pendant l'exécution actuelle**
- **Preuves.** `SecurityConfig.java:92-93` (`permitAll` si `swagger.enabled`), activé par `-Dhirelink.swagger.enabled=true`.
- **Condition d'exploitation.** Toute personne qui atteint le port 8081 obtient la carte complète des 297 routes. Le risque est limité tant que le port reste local, mais il devient réel dès qu'il est exposé (tunnel, démo, réseau de l'école).
- **Correction recommandée.** Réserver Swagger à l'admin (`hasRole`), ou le désactiver en dehors du poste de développement.

**E4. Limites de débit en mémoire seulement**
- **Preuves.** `B/security/AuthThrottle.java:19` (`ConcurrentHashMap`) : les compteurs de verrouillage et de codes repartent à zéro à chaque redémarrage et ne sont pas partagés entre plusieurs instances. Plafond global de 600 requêtes par minute et par IP (`RateLimitFilter.java:26`). Derrière un proxy en local, `getRemoteAddr` peut donner la même IP pour tout le monde.
- **Correction recommandée.** Stocker les compteurs en base ou dans Redis. Prévoir un écran admin « Sécurité » : IP et comptes verrouillés, déblocage, seuils réglables.

**E5. Redirection de l'API par `?api=`, et jeton dans le `localStorage`**
- **Preuves.**
  - `F/js/config.js` : `?api=https://hote` redirige tous les appels de l'onglet, mot de passe et jeton compris.
  - Les pages ont une CSP `connect-src` qui limite aux ports locaux, ce qui atténue le risque, **mais `F/invitation.html` n'a pas de CSP**.
  - Le jeton d'accès est dans `localStorage` (`F/js/api.js:99-105`) : n'importe quelle faille XSS peut le voler.
- **Condition d'exploitation.** Un lien d'hameçonnage vers la vraie page d'invitation, avec `?api=` pointant vers un serveur tiers.
- **Correction recommandée.**
  - Supprimer `?api=` en production, ou le restreindre à `localhost`.
  - Mettre une CSP sur toutes les pages.
  - Garder le jeton d'accès en mémoire et s'appuyer sur le cookie de rafraîchissement, qui est déjà voir le fichier d'identifiants local (non versionné, non servi par l'application).

### Moyen

- **M5. Pack offert « après 3 mois » obtenu trop tôt** (`B/service/PlanPackCreditService.java:121-137`). La série de mois compte jusqu'à la fin de la **dernière période payée**, y compris dans le futur. Payer 3 mois d'avance, ou trois factures simulées (C1), ouvre le pack **immédiatement**. *Correction :* compter les mois **écoulés** et réellement encaissés (`min(fin, maintenant)`), et suspendre le droit en cas de remboursement ou de litige.
- **M6. Promotions sans limite** (`BillingPromotionService.java:116-133`, modèle `BillingPromotion`). Il n'y a ni nombre maximal d'utilisations, ni limite par compte. Une remise `FIXED` égale au prix donne 0 MAD, alors que 100 % n'est interdit que pour `PERCENT`. Aucun écran n'existe. La table est vide aujourd'hui. *Correction :* ajouter `max_redemptions`, une limite par compte, un plancher de prix et un écran avec historique.
- **M7. IA sans crédit.** `B/service/CvAiExtractionService.java:78` appelle le modèle d'IA à chaque import de CV **sans réserver de crédit**, donc avec un coût non borné. `AiAssistController.java:243-263` vérifie la limite de 30 explications gratuites par jour **sans verrou**, ce qui permet de la dépasser avec des requêtes simultanées. *Correction :* compteur verrouillé, quota d'imports, écran « Coûts IA » par fournisseur et par modèle.
- **M8. Google en mode démo par défaut** (`B/service/GoogleTokenService.java:20`). La valeur par défaut est `@Value("${hirelink.google.dev-bypass:true}")` : si la propriété manque, le mode démo s'active. Le fichier `.properties` la met à `false`, mais le code devrait se fermer par défaut. *Correction :* mettre `false` par défaut.
- **M9. Motif « Autre » rangé sous un code retiré** (`ApplicationService.java:473-482`). Un refus « OTHER:… » est enregistré avec `OTHER_CATALOG`, qui est inactif dans le catalogue. Le texte libre part au candidat sans modération. *Correction :* utiliser `REF06`, filtrer le texte (insultes, critères discriminatoires) et le journaliser.
- **M10. Garde admin uniquement au niveau de l'URL** pour `AdminBillingPromotionController` et `SupportController` (pas de `@PreAuthorize` ni de `requireAdmin`). Ils ne sont protégés que par la règle `/api/v1/admin/**` (`SecurityConfig.java:106`). Un déplacement de route les exposerait. *Correction :* ajouter `@PreAuthorize("hasRole('ADMINISTRATEUR')")` sur la classe.
- **M11. Gestion des comptes trop limitée.** Pas de pagination ni de filtre serveur (`findAll`). Pas de motif de suspension. Pas de déconnexion forcée séparée. Pas de réinitialisation de la double authentification ni du mot de passe. Pas de vue des sessions ni des connexions d'un compte.
- **M12. Un recruteur non propriétaire peut renommer l'entreprise** et changer son ICE (`OrganizationService.java:674`). Cela relance la vérification, mais c'est un risque d'usurpation au sein de l'équipe.
- **M13. Données incohérentes** : 18 factures payées sans transaction, et 139 sessions admin ouvertes.

### Faible

- CSRF désactivé (`SecurityConfig.java:54`). C'est acceptable avec un jeton Bearer : le cookie de rafraîchissement est `SameSite=Strict` et protégé par un en-tête dédié.
- Un lien de justificatif expert peut être en `http://` (`ExpertProofService.java:77`).
- La CSP autorise `style-src 'unsafe-inline'`.
- Des fichiers de crash JVM (`hs_err`, `replay`) traînent dans le dépôt. Ils sont ignorés par Git, mais restent sur le disque.

### Ce qui tient (vérifié)

- `/api/v1/admin/**` exige le rôle admin (`SecurityConfig.java:106`), et `requireAdmin` est présent dans `AdminController`. `/billing/public-plans` est correctement ouvert à tous.
- Le JWT est signé en HS256, avec émetteur, audience, typ et durée de 15 minutes contrôlés. L'état du compte et de la session est relu à chaque requête (`JwtAuthFilter.java:228-229`).
- Codes à usage unique : 5 essais au maximum, verrouillage par IP. Réinitialisation du mot de passe limitée. Politique de mot de passe et BCrypt de coût 12.
- Fichiers déposés : CV de 8 Mo, logos de 2 Mo (SVG refusé), justificatifs de 5 Mo en PDF, JPG ou PNG. Le type est reconnu par le contenu et les chemins normalisés (`CvStorage.java:100-106`, `OrgLogoStorage.java:63-69`).
- Paiement : montant fixé par la facture, contrôle du débiteur, clé unique, « déjà payée » refusé. Seuls les 4 derniers chiffres et la marque de la carte sont conservés.
- Crédits IA réservés sous verrou de ligne, et rendus en cas d'échec ou d'appel au modèle local.
- Motif de refus : seul un motif actif est accepté (`ApplicationService.java:485-486`).
- Aperçu des e-mails dans une iframe `sandbox`, données échappées dans l'interface admin (`esc`). Erreurs sans pile d'appels.

---

## 3. Ce qu'il manque pour garder le contrôle total

1. **Plusieurs admins, avec des rôles séparés**, la double authentification imposée, des sessions admin courtes (moins de 8 h) et la confirmation de l'action par passkey pour les actions sensibles.
2. **Paiements** : vrai prestataire, rapprochement des paiements, remboursements, litiges, factures payées sans transaction, export comptable.
3. **Signalements** : un écran de modération (la route existe, mais aucun écran).
4. **Catalogue des motifs de refus** modifiable (création, désactivation, libellé, ordre) avec historique, et statistiques d'usage par motif et par entreprise.
5. **Promotions** : écran, plafonds, historique.
6. **Vérification manuelle des entreprises** : file d'attente, pièces, décision avec motif, et pas seulement le retrait du badge.
7. **Fiche complète d'un compte** : sessions, connexions, appareils, double authentification, réinitialisation, motif de suspension, historique, données RGPD (export et effacement).
8. **Candidatures** : consultation du détail en lecture, journalisée et avec motif (litiges, signalements de discrimination).
9. **Coûts IA** : par fournisseur et par modèle, alertes de dépassement, quotas réglables, et coupure d'urgence d'une fonction ou d'un fournisseur.
10. **Sécurité** : IP et comptes verrouillés, échecs de connexion, connexions anormales (nouveau pays ou appareil), alertes par e-mail.
11. **Paramètres système** en lecture : mode démo, Swagger, journalisation des codes, faux paiement, avec une alerte rouge si l'un d'eux est actif.
12. **Journal immuable** couvrant toutes les lectures et écritures sensibles, avec export signé.
13. **Annonces externes** : synchronisation, masquage, sources (les routes existent, sans écran).
14. **Modèles d'e-mails** : prévisualisation, version, envoi de test.

---

## 4. Proposition : un espace admin complet

### 4.1 Rôles admin (RBAC)

| Rôle | Périmètre |
|---|---|
| `SUPER_ADMIN` (2 personnes au moins) | Rôles admin, paramètres système, approbation des actions « 4 yeux » |
| `ADMIN_SUPPORT` | Utilisateurs (sans suppression), support, lecture des candidatures avec motif |
| `ADMIN_MODERATION` | Offres, signalements, entreprises et vérification, vocabulaire, motifs de refus |
| `ADMIN_FINANCE` | Formules et tarifs (proposition), paiements, factures, remboursements, versements aux experts |
| `ADMIN_EXPERTS` | Experts, justificatifs, packs, réservations (sans versements) |
| `AUDITEUR` (lecture seule) | Journaux, exports, tableaux de bord |

**Contrôles communs à tous les rôles**
- Double authentification obligatoire (TOTP ou passkey). La connexion par code e-mail est interdite.
- Session de 8 h au maximum, déconnexion après 30 minutes d'inactivité, liste d'IP autorisées en option.
- Actions sensibles : nouvelle saisie de la double authentification, **motif obligatoire**, confirmation qui rappelle l'élément visé.
- Journal en ajout seul, chaîné par empreinte. Chaque ligne porte l'admin, le rôle, l'IP, l'appareil, les valeurs avant/après et le motif.
- Alertes en temps réel : tarif modifié, entreprise supprimée, admin créé, faux paiement actif, échecs de connexion admin.

### 4.2 Sections

| # | Section | Rôle de la section | Données | Actions | Contrôles de sécurité |
|---|---|---|---|---|---|
| 1 | **Tableau de bord** | Vue d'ensemble et alertes | Revenus, inscriptions, files « à traiter » (vérifications, signalements, experts, litiges, support), coûts IA, **voyants système** (démo, Swagger, faux paiement, journalisation des codes) | Accès direct aux files | Lecture. Voyant rouge si un réglage de développement est actif en production |
| 2 | **Utilisateurs & rôles** | Gérer les comptes | Liste paginée et filtrée, fiche avec sessions, connexions, double authentification, formule, organisation, historique | Suspendre ou réactiver (motif obligatoire), déconnexion forcée, réinitialiser la double authentification ou le mot de passe (lien envoyé, jamais affiché), export ou effacement RGPD | Suspension par `ADMIN_SUPPORT` ; effacement et changement de rôle admin par `SUPER_ADMIN` avec double validation ; tout est journalisé |
| 2b | Rôles admin | Gérer les administrateurs | Admins, rôles, dernière connexion, état de la double authentification | Inviter, retirer, changer de rôle | `SUPER_ADMIN` + double validation ; au moins 2 super-admins |
| 3 | **Entreprises & vérification** | Faire confiance aux employeurs | File `PENDING_REVIEW` : domaine, ICE, registre, pièces, similarité avec des marques connues | Approuver ou refuser (motif), retirer le badge, désactiver, retirer, fusionner des doublons | `ADMIN_MODERATION` ; suppression avec double validation ; décision visible par l'entreprise |
| 4 | **Offres & modération** | Qualité et sécurité des offres | Offres, score de fraude (`FraudOfferScanService`), signalements liés, annonces externes | Suspendre (motif), rétablir, dépublier, masquer une annonce externe, synchroniser une source | `ADMIN_MODERATION` ; notification au recruteur |
| 5 | **Signalements** | Traiter les alertes des utilisateurs | Signalements d'offres et d'experts, statut, délai de traitement | Prendre en charge, classer, sanctionner (renvoie vers Offres, Experts ou Utilisateurs) | `ADMIN_MODERATION` ; délai de traitement suivi |
| 6 | **Candidatures & motifs de refus** | Recrutement équitable | Statistiques par statut, entreprise et motif ; détail d'une candidature en lecture | **Catalogue des motifs** : créer, modifier le libellé (nouvelle version), désactiver (jamais supprimer), réordonner ; historique des versions ; nombre d'usages par motif ; revue des textes « Autre » | Modification par `ADMIN_MODERATION` avec motif ; lecture d'une candidature journalisée avec motif ; codes retirés non modifiables |
| 7 | **Formules, tarifs & crédits IA** | Catalogue commercial | Formules **versionnées** (prix, crédits, date d'effet), formules retirées en lecture seule, simulation de l'effet sur les abonnés | Proposer une nouvelle version, puis approbation par un second admin | `ADMIN_FINANCE` propose, `SUPER_ADMIN` approuve ; bornes de prix et de crédits ; audit avant/après |
| 7b | Promotions | Codes de réduction | Codes, plafonds, usages, historique | Créer, activer, désactiver | Plafond total et par compte, plancher de prix, motif |
| 8 | **Abonnés Pro & usage** | Suivre la valeur et les abus | Abonnés, échéances, crédits consommés, vues sponsorisées, coût IA par fournisseur et par modèle, comptes anormaux | Ajuster les crédits (geste commercial, plafonné), couper une fonction ou un fournisseur IA | Ajustement par `ADMIN_FINANCE` avec motif ; coupure d'urgence journalisée |
| 9 | **Paiements, factures & litiges** | Argent entrant | Transactions du prestataire, webhooks reçus, factures, **anomalies** (payée sans transaction, montant différent, faux paiement) | Rembourser (partiellement ou en totalité), avoir, ouvrir ou clôturer un litige, exporter pour la comptabilité | `ADMIN_FINANCE` ; remboursement au-delà d'un seuil avec double validation ; aucune modification directe d'une facture |
| 10 | **Packs, experts, justificatifs & commissions** | Accompagnement | Candidatures experts, justificatifs (consultation journalisée), packs, réservations, séances, avis, gains et versements | Approuver ou refuser un expert (motif), gérer les packs, attribuer, clôturer, masquer un avis, **verser** | `ADMIN_EXPERTS` gère, `ADMIN_FINANCE` verse ; la clôture d'une séance exige une preuve (séance tenue, accord du candidat) |
| 11 | **Contenus** | Pages et textes publics | Mentions légales et versions CGU, FAQ, vocabulaire proposé | Publier une version et forcer une nouvelle acceptation | `SUPER_ADMIN` pour les CGU ; versionné |
| 12 | **E-mails & modèles** | Communication | Journal d'envoi, erreurs, modèles versionnés | Prévisualiser, envoyer un test, renvoyer, éditer un modèle | Lecture du contenu journalisée ; les codes ne sont jamais conservés |
| 13 | **Journaux d'audit & sécurité** | Traçabilité | Audit immuable (filtres, vérification de la chaîne), connexions, échecs, verrouillages, refus d'accès, alertes | Exporter (signé et journalisé), débloquer une IP ou un compte, régler les seuils | `AUDITEUR` en lecture ; déblocage par `SUPER_ADMIN` |
| 14 | **Paramètres système** | Configuration | Profil actif, état de Swagger, démo, faux paiement, journalisation des codes, Google démo, CORS, fournisseurs IA, sources externes | Lecture ; bascule à chaud seulement pour les interrupteurs d'urgence (couper l'IA, couper les inscriptions) | `SUPER_ADMIN` ; les secrets ne sont jamais affichés |
| 15 | **Mode démo** | Démonstrations sans risque | État, comptes `@hirelink.test`, données de démonstration | Purger les comptes de démo, régénérer leurs mots de passe | Impossible sur `realdb` ou `prod` ; journalisé |

### 4.3 Ordre de mise en œuvre conseillé (rien n'a été exécuté)

1. **Tout de suite (configuration et compte)** : changer le mot de passe admin et le retirer des docs, activer la double authentification, révoquer les 139 sessions, désactiver `demo.enabled`, `otp.log-to-console` et Swagger sur `realdb`, purger les journaux qui contiennent des codes.
2. **Paiement** : limiter le faux paiement au profil de développement, puis brancher un prestataire avec webhook signé.
3. **Rôles admin et journal immuable**, puis audit des tarifs, du support, du vocabulaire et des lectures sensibles.
4. **Vérification manuelle des entreprises.**
5. **Écrans manquants** : signalements, promotions, catalogue des motifs, annonces externes, fiche complète d'un compte, sécurité.
6. **Corrections Moyen** : M5 à M13.
