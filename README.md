# HireLink

**HireLink est une application ATS de recrutement** conçue comme projet pédagogique à l’ENSA Tétouan. Elle réunit un espace candidat, un espace recruteur/organisation et une administration dans une même application web.

Ce README décrit le code, la configuration et les scripts présents dans ce dépôt. Les services externes, comptes de démonstration et fonctions de paiement dépendent de la configuration et des données de la base : leur présence dans l’interface ne signifie pas qu’un fournisseur tiers est configuré ou qu’un envoi réel est activé.

---

## 1. Fonctionnalités et parcours par rôle

### Candidat

- Créer et gérer son profil, ses compétences, ses expériences, ses formations, ses langues et ses préférences.
- Importer un CV en **PDF contenant du texte sélectionnable ou DOCX**. Les images, PDF scannés et autres formats sont refusés. Le texte et les sections proposés restent à vérifier par le candidat avant enregistrement.
- Rechercher les offres HireLink et consulter séparément des résultats Web externes. Les offres externes renvoient vers leur source et ne créent pas une candidature HireLink.
- Consulter les offres, les critères présents/manquants et, avec la formule Pro, le score de compatibilité.
- Postuler, suivre l’état de ses candidatures, consulter les entretiens et notifications, suivre des organisations et créer des critères d’alerte.

### Recruteur et organisation

- Créer, publier, modifier, fermer, dupliquer et archiver des offres.
- Traiter les candidatures dans un pipeline avec transitions contrôlées par le serveur, motifs de refus, entretiens, notes et calendrier.
- Gérer les membres d’une organisation, les invitations, les rôles, les événements et les informations de l’entreprise.
- Utiliser la préparation d’entretien, les brouillons assistés et les outils d’aide à la décision; les résultats automatiques n’effectuent pas de décision de recrutement.

Rôles d’organisation (distincts des rôles de plateforme) : **OWNER** affiché « Créateur », **RECRUTEUR** affiché « Recruteur », **HIRING_MANAGER** affiché « Accès limité ». Seul le Créateur invite, change un rôle, met un membre en pause ou transfère le rôle de créateur. On ne peut pas inviter un Créateur ni un Accès limité : seule l’invitation d’un Recruteur est proposée. Le rôle Accès limité existe encore en base pour les membres qui l’ont déjà ; il n’est plus attribué. Un compte n’a qu’un seul espace actif. Un recruteur sans département traite toutes les offres de l’espace. Un recruteur rattaché à un département voit toutes les offres (cases colorées, cadenas sur les autres départements) et ne peut traiter que celles de son département ; le Créateur traite tout. Sièges : 1 en Gratuit, 5 en HireLink Pro (un espace déjà au-delà conserve ses membres).

### Administrateur

- Consulter les statistiques, comptes, organisations, offres signalées, factures et journaux.
- Modérer les propositions de nouvelles valeurs de catalogue.
- Gérer les plans, les promotions et les opérations de modération.

### Parcours principaux

1. **Candidat** : profil et CV → recherche/compatibilité → candidature (Offre en lecture, CV, Lettre, Votre situation, Questions de l’offre le cas échéant, Envoi) → notifications et suivi.
2. **Recruteur** : espace d’organisation → création/publication d’offre → pipeline → entretien → décision.
3. **Administrateur** : supervision → modération → gestion des comptes, offres, organisations et paramètres de facturation.

---

## 2. Progression du profil et compatibilité

La progression du profil est calculée côté serveur par une formule unique sur `POST /api/v1/me/progress`, également appliquée à l’aperçu d’import :

| Information | Poids |
|---|---:|
| Identité | 10 |
| Téléphone | 5 |
| Ville ou pays | 5 |
| CV enregistré | 5 |
| Expérience | 30 |
| Formation | 15 |
| Au moins trois compétences techniques | 15 |
| Langue | 5 |
| Métiers recherchés | 5 |
| Lieu ou mode de travail | 2,5 |
| Contrats préférés | 2,5 |
| **Total** | **100** |

Les renseignements facultatifs (nationalité, naissance, genre) ne comptent pas dans cette formule. Une information proposée par l’import est projetée dans le brouillon; elle ne devient pas une donnée enregistrée sans validation.

Le score local de compatibilité prend en compte les compétences requises (45), compétences appréciées (5), langues (10), expérience (15), formation (5), contrat (10) et lieu/mode (10). Les critères non précisés par l’offre sont exclus et les poids applicables sont renormalisés. Un profil sans aucune donnée confirmée n’a pas de score affiché; avec un profil partiel, une donnée absente vaut zéro pour le critère demandé et signale un profil incomplet. Si moins de la moitié des compétences requises sont couvertes, le score total est plafonné à `min(60, couverture des compétences + 20)`. Le score sert au tri et à l’explication, pas à accepter ou refuser automatiquement un candidat.

---

## 3. Architecture technique

```
Frontend (HTML/CSS/JS)  :5500
        │  HTTP / JSON
        ▼
API Spring Boot /api/v1  :8081
        │
Controller → Service → Repository → MariaDB / MySQL
```

| Couche | Techno |
|--------|--------|
| Backend | Spring Boot 3.3 · Java 21 · Maven · REST · Spring Security · JPA |
| Frontend | Pages HTML/CSS/JS sans framework SPA; interface responsive |
| Base | MariaDB 10.4+ (XAMPP) ou MySQL 8 (utf8mb4) |
| Tests | JUnit 5 · intégration ciblée · Playwright (`e2e/`) |

### Organisation du dépôt

| Chemin | Contenu |
|---|---|
| `backend/src/main/java/ma/ensat/hirelink/controller/` | Contrôleurs HTTP `/api/v1` |
| `backend/src/main/java/ma/ensat/hirelink/service/` | Règles métier, orchestration, recherche, IA, mails et fichiers |
| `backend/src/main/java/ma/ensat/hirelink/model/` | Entités JPA et enums métier |
| `backend/src/main/java/ma/ensat/hirelink/repository/` | Accès aux données Spring Data |
| `backend/src/main/resources/` | Propriétés Spring, catalogues et données embarquées |
| `frontend/` | Pages publiques, pages candidat/recruteur/admin, CSS, JS et ressources |
| `database/migrations/` | Schéma et migrations SQL versionnées |
| `scripts/` | Lancement, vérification des prérequis, arrêt et utilitaires Windows |
| `e2e/` | Scénarios navigateur Playwright et configuration de test isolée |
| `docs/` | Guides opératoires, sécurité, API, migrations et documentation fonctionnelle |

### Modules métier

- **Authentification et compte** : connexion par mot de passe ou OTP, réinitialisation, sessions, MFA TOTP, passkeys et Google facultatif.
- **Profil et CV** : profil candidat, progression, expériences/formations structurées, lecture PDF/DOCX sans OCR, brouillon d’import et annulation de la dernière importation pendant sa période de conservation.
- **Catalogue et recherche** : offres HireLink, filtres, suggestions, normalisation des accents/fautes, synonymes, classement « pour toi », compatibilité et propositions de termes soumises à modération.
- **Recrutement** : offres, organisations et membres, candidatures, transitions de pipeline, entretiens, événements, notes, refus et scorecards.
- **Notifications et messagerie** : notifications persistées avec flux SSE, e-mails transactionnels et boîte d’envoi administrateur.
- **Facturation** : plans, quotas/crédits, abonnements, factures PDF et promotions. L’écran propose un **paiement par carte**. Aucun numéro de carte complet ni cryptogramme n’est conservé. Aucun débit bancaire n’est effectué tant qu’un prestataire de paiement n’est pas branché.
- **Administration et conformité** : rôles admin, audit, modération, consentements légaux, export de données et opérations de gestion.

### API principale

Base d’API : `/api/v1`. Les routes protégées exigent un jeton Bearer; certaines lectures publiques (santé, offres publiques, catalogue, logos) sont accessibles sans connexion. L’accès administrateur est contrôlé côté serveur.

| Domaine | Préfixes utiles |
|---|---|
| Authentification | `/auth` |
| Profil, CV, carrière et progression | `/me`, `/cv` |
| Offres | `/offers` |
| Candidatures et entretiens | `/applications` |
| Organisations et membres | `/organizations` |
| Suggestions et catalogue | `/catalog`, `/skills` |
| Offres Web externes | `/external-offers`, `/catalog/web-offers` |
| Alertes candidat | `/job-alerts` |
| Notifications | `/notifications` |
| IA | `/ai` |
| Abonnements et factures | `/billing` |
| Administration | `/admin` |
| Santé | `/health` |

La liste détaillée des routes et paramètres est dans [`docs/API.md`](docs/API.md). La documentation Swagger est désactivée par défaut.

### État et persistance

Le backend est l’autorité pour les rôles, la propriété des ressources, les états de candidature, le score, les validations et les règles de facturation. Les données relationnelles sont stockées dans MariaDB/MySQL. Les CV et logos sont dans le stockage fichiers configuré; les avatars sont stockés en base. Les migrations couvrent notamment utilisateurs, organisations, offres, candidatures, facturation, consentement, catalogue, import CV, modération et alertes.

Migrations notables :

| Migration | Objet principal |
|---|---|
| V000 | Schéma initial — contient des opérations destructrices; uniquement pour base isolée neuve |
| V001–V006 | Consentements, offres externes, qualité de source et catalogue |
| V008–V011 | Filtres de catalogue, support, avatars et accès organisation |
| V012 | Brouillons CV, éléments proposés et versions restaurables |
| V013–V014 | Promotions de facturation et alignement du profil |
| V015 | Modération des nouvelles valeurs de catalogue |
| V016 | Stockage d’offres externes et abonnements aux alertes |
| V017 | Identifiants source dans le catalogue |
| V024–V027 | CV multi-fichiers, pipeline et préparation professionnelle |
| V028 | Classification des annonces, éligibilité remote, échéances et attribution |

La base officielle locale est `hirelink`; son lancement passe par le profil `realdb`, `ddl-auto=validate` et une confirmation explicite. V028 a été appliquée de façon additive après une sauvegarde complète. Ne jamais utiliser V000, `create-drop`, `update` ou le runner de tests sur cette base.

Les tests automatisés utilisent `scripts\TESTS-BACKEND-TEMP.ps1`, qui crée des schémas isolés `hirelink_ci_tmp_*`, lance Maven et les supprime ensuite. `database\apply-migrations.ps1` refuse les bases officielles et les anciens schémas permanents.

---

## 4. Prérequis

| Outil | Version minimale |
|-------|------------------|
| JDK | 21+ |
| Maven | 3.9+ |
| Base de données | XAMPP (MariaDB 10.4+) ou MySQL 8 |
| Python | 3.x (serveur statique du frontend) |
| Navigateur | Chrome, Edge ou Firefox |
| Node.js | 18+ (uniquement pour les tests Playwright) |

Vérification sous Windows : `scripts\VERIFY-PREREQS.bat`. Le script vérifie les outils et ports sans installer de dépendances ni arrêter de processus.

---

## 5. Installation pas à pas

1. Récupérer le dépôt (clone Git ou archive fournie).
2. Démarrer **MySQL** dans le panneau XAMPP. Démarrer **Apache** également si phpMyAdmin est utilisé.
3. La base officielle existante `hirelink` est utilisée par le profil `realdb`; ne la créez pas, ne la réinitialisez pas et ne lui appliquez jamais V000.
4. Pour consulter les données, ouvrir phpMyAdmin (`http://localhost/phpmyadmin`) si Apache est lancé, puis sélectionner `hirelink`.
5. Pour les tests automatisés, utiliser le lanceur temporaire décrit à la section 7. Il crée et supprime les schémas de test; aucune base `hirelink_test` permanente n’est requise.

La configuration générique n’a pas de base de test par défaut. `backend\application-local.properties` peut contenir des secrets locaux; le lanceur officiel force le profil `realdb`, la validation du schéma, aucun seed et aucune migration au démarrage.

---

## 6. Configuration

Modèles **sans secrets** :

- `backend/src/main/resources/application-local.properties.example`
- `.env.example`

| Sujet | Configuration locale |
|-------|------------------------|
| Base de données officielle | `hirelink`, profil `realdb`, `ddl-auto=validate`; seed et migrations de démarrage coupés |
| Bases de test | Schémas temporaires `hirelink_ci_tmp_*`, créés et supprimés par le runner |
| Jeu de données | `hirelink.seed.enabled=false`; aucun compte ni fixture n’est créé automatiquement |
| JWT | Secret généré localement si absent, fichier ignoré par Git |
| SMTP | Avec le lanceur test, neutralisé; les e-mails ne sont pas envoyés |
| IA / LLM | Sans clé fournisseur, l’application retombe sur le fournisseur local; avec une clé, un fournisseur externe peut être appelé |
| Recherche Web | Activée pour une recherche initiée par l’utilisateur; requêtes directes vers les sources configurées |
| Imports externes planifiés | Wadifa Info et Remote OK actifs sur l’officielle toutes les 12 h; ATS, fixtures Maroc et Jooble désactivés |
| URL FE/BE | Frontend `5500`, API `8081` |
| Paiement | Démonstration — aucune carte bancaire débitée |
| Documentation API | Swagger désactivé par défaut |

Les paramètres sont dans `backend/src/main/resources/application.properties`; les secrets locaux doivent rester dans `backend\application-local.properties` ou l’environnement et ne jamais être commités. Ne pas copier une configuration locale qui redirige vers `hirelink`.

### Sources d’offres externes

- **Recherche Web à la demande** : Remote OK seulement est activé; les résultats passent après le catalogue MySQL et restent identifiés par leur source et leur URL d’origine.
- **Import persistant** : Wadifa Info (concours publics, attribution CC BY 4.0, limite d’une requête/minute) et Remote OK sont synchronisés en arrière-plan toutes les 12 heures. Les offres expirées ou dont la qualité de lien échoue sont exclues/quarantainées.
- **Sources non activées** : Jawb, Alwadifa Maroc, Dreamjob, Teletravail.ma, Himalayas, We Work Remotely, Dev Global Jobs, Remotive, Arbeitnow, Jooble et les boards ATS restent désactivés tant que l’autorisation de republication n’est pas établie. Jooble est préparé avec `HIRELINK_JOOBLE_API_KEY`, mais n’est pas appelé.
- **Classification et filtres** : offres d’emploi vs concours, Maroc vs télétravail vs international, éligibilité Maroc (inconnue reste « à vérifier »), date limite, source, pays/ville et contrat.
- **Alertes** : les nouvelles offres importées déclenchent une notification dans HireLink quand elles correspondent à une alerte enregistrée. L’envoi d’e-mails d’alerte n’est pas activé.

Les services externes peuvent changer, limiter ou retirer leur API. Le premier import officiel a reçu un flux Wadifa vide (aucune offre ajoutée) et a importé 23 nouvelles annonces Remote OK. L’attribution et les liens d’origine sont conservés; l’éligibilité au Maroc des offres remote non confirmées reste « inconnue ».

---

## 7. Configuration et lancement sous Windows

Lancer les serveurs dans deux fenêtres `cmd.exe`, depuis la racine du dépôt :

```bat
cd /d C:\chemin\vers\HireLink
scripts\VERIFY-PREREQS.bat
```

Fenêtre backend — application officielle `hirelink`, schéma en validation et seed désactivé :

```bat
cd /d C:\chemin\vers\HireLink
set HIRELINK_REALDB_CONFIRMATION=I_CONFIRM_HIRELINK_REALDB
scripts\LANCER-BACKEND.bat
```

Remplacer `C:\chemin\vers\HireLink` par le dossier du clone. Le lanceur exige cette confirmation explicite, utilise `hirelink` et démarre le backend sur `8081`. Il suppose MySQL sur `127.0.0.1:3306` et root sans mot de passe; configurer HIRELINK_REALDB_URL, HIRELINK_REALDB_USER et `HIRELINK_REALDB_PASSWORD` si nécessaire.

Pour les tests backend, sans serveur permanent ni base conservée :

```bat
cd /d C:\chemin\vers\HireLink
scripts\LANCER-BACKEND-TEST.bat
```

Cette commande crée les schémas temporaires, exécute `mvn test`, puis les supprime. Elle ne lance pas un backend sur `18081`.

Fenêtre frontend :

```bat
cd /d C:\chemin\vers\HireLink
scripts\LANCER-FRONTEND.bat
```

Équivalent manuel du frontend :

```bat
cd /d C:\chemin\vers\HireLink\frontend
py -m http.server 5500
```

Ouvrir `http://localhost:5500/`. Connexion : `http://localhost:5500/auth.html?mode=login`. Santé API : `http://127.0.0.1:8081/api/v1/health`.

`scripts\LANCER-BACKEND.bat` est le lanceur officiel et sélectionne `realdb`. Les ports peuvent être configurés via `HIRELINK_PORT` et `HIRELINK_FE_PORT`.

---

## 8. Comptes de démonstration

Les comptes de démonstration vivent dans une base séparée, **`hirelink_demo`**, jamais dans la base officielle `hirelink`. Le profil Spring `demo` (`backend/src/main/resources/application-demo.properties`) pointe sur cette base et y active le seed. Les profils `realdb` et `prod` forcent `hirelink.seed.enabled=false` et `hirelink.demo.enabled=false` : aucune donnée de démonstration n’y est créée.

Préparation et démarrage de la démonstration :

```powershell
# 1) Créer ou recréer le schéma de démonstration (V000 puis V001…V047)
powershell -NoProfile -ExecutionPolicy Bypass -File database\apply-migrations-demo.ps1 -Fresh

# 2) Démarrer l’API avec le profil demo (port 8082 si le backend officiel occupe 8081)
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=demo" "-Dspring-boot.run.arguments=--server.port=8082"
```

Variables facultatives : `HIRELINK_DEMO_DB_URL`, `HIRELINK_DEMO_DB_USER`, `HIRELINK_DEMO_DB_PASSWORD`. Le script `apply-migrations-demo.ps1` refuse toute autre base que `hirelink_demo` ; `-Fresh` ne supprime que cette base jetable. Le script `database/apply-migrations.ps1` reste réservé aux schémas temporaires `hirelink_ci_tmp_*`.

Tout compte créé par le seed ou les comptes de test porte le drapeau `is_demo` (migration `V047`) : un badge **Démo** apparaît dans l’en-tête de l’application et dans les listes et fiches d’administration.

Mot de passe : voir le fichier d'identifiants local (non versionné, non servi par l'application).

| E-mail | Rôle affiché |
|--------|----------------|
| `candidat@hirelink.ma` | Candidat |
| `s.elamrani@gmail.com` | Candidat |
| `a.tazi@gmail.com` | Candidat |
| `n.bennani@atlasdigital.ma` | Créateur · Atlas Digital |
| `k.benali@atlasdigital.ma` | Recruteur · Atlas Digital |
| `m.alaoui@atlasdigital.ma` | Accès limité · Atlas Digital (rôle historique, plus proposé à l’invitation) |
| `recruteur@hirelink.ma` | Recruteur · Atlas Digital |
| `admin@hirelink.ma` | Administrateur (créé par le seed de démo lorsqu’il s’exécute) |

En production, l’amorçage d’un premier administrateur, s’il n’en existe pas, se fait avec `HIRELINK_ADMIN_EMAIL` et `HIRELINK_ADMIN_PASSWORD`. Ne pas copier ces valeurs dans la documentation.


---

## 9. Parcours de test recommandés

1. **Candidat** : connexion → offres → candidature + CV → suivi.
2. **Recruteur / Créateur** : création d’offre (dont l’étape Pipeline à la création) → publication → candidatures → pipeline → entretien → décision.
3. **Administrateur** : tableau de bord → entreprises → comptes → journal d’activité et e-mails.
4. **Abonnement** : choix d’une formule (entreprise : Gratuit ou HireLink Pro ; candidat : Gratuit ou Pro) → paiement par carte → facture.
5. **Négatif** : un candidat ne peut pas lire le CV d’une candidature qui n’est pas la sienne (403/404).

---

## 10. Paiement

L’écran est un **paiement par carte**. Il crée des enregistrements locaux (abonnement / facture). **Aucun débit bancaire** n’est effectué tant qu’un prestataire n’est pas branché. Aucun numéro de carte complet ni cryptogramme n’est conservé. Les formules affichées sont Gratuit et HireLink Pro pour l’entreprise, Gratuit et Pro pour le candidat (les anciens codes ACCES, PREMIUM et ENTREPRISE sont lus comme ces formules).

---

## 11. Limites IA / SMTP

- **Sans SMTP** : messages enregistrés et visibles dans l’administration — **ne pas** les présenter comme « e-mail envoyé ».
- **Sans clé LLM** : analyse en repli local — **ne pas** la présenter comme une analyse du fournisseur IA.
- Crédits IA : réservation puis règlement selon la formule ; la concurrence est couverte par des tests d’intégration.

---

## 12. Résolution des problèmes courants

| Symptôme | Piste |
|----------|--------|
| Port déjà utilisé | Vérifier le processus avec `netstat -ano`; arrêter d’abord avec Ctrl+C dans sa fenêtre. `ARRETER-HIRELINK.bat` est le recours ciblé si nécessaire. |
| Base existe déjà | Ne pas choisir un autre nom pour créer une base durable; tests seulement via les schémas temporaires du runner |
| Le frontend n’atteint pas l’API | CORS : `HIRELINK_FE_ORIGIN` doit correspondre à l’URL réelle du frontend |
| MFA admin | Voir `docs/ADMIN_MFA_DEMO.md` |
| Connexion refusée | Vérifier MySQL, l’existence de `hirelink`, puis HIRELINK_REALDB_URL et ses identifiants |
| Échec `ddl-auto=validate` | Comparer le schéma avec les migrations; ne pas contourner en passant à `update` sans comprendre l’écart |

---

## 13. Exécution des tests

```bat
scripts\LANCER-BACKEND-TEST.bat
```

Le runner crée des schémas temporaires distincts, exécute la suite backend puis les supprime. Ne lancez pas `mvn test` directement sans définir ces schémas; ne ciblez jamais `hirelink`.

```bat
cd e2e
npm install
npx playwright test
```

Playwright utilise les URL `HL_FE` et `HL_API`; configurez-les vers un environnement temporaire isolé. Ne pointez pas les tests E2E vers l'application officielle `5500`/`8081` ni vers `hirelink`. Playwright couvre Chromium et un projet mobile.
Intégration continue : `.github/workflows/ci.yml`.

---

## 14. Arrêt

Arrêt normal : dans chaque fenêtre backend/frontend, appuyer sur **Ctrl+C**. Pour arrêter seulement les processus à l’écoute sur les ports HireLink lorsqu’ils ne répondent plus :

```bat
scripts\ARRETER-HIRELINK.bat
```

Le script lit `netstat` et force l’arrêt des processus trouvés sur les ports configurés (8081 et 5500 par défaut). Il ne les identifie pas comme étant HireLink : vérifier les PID affichés et ne l’utiliser qu’après avoir confirmé qu’il s’agit des processus de l’application.

---

## Docs utiles

| Document | Fichier |
|----------|---------|
| MFA admin démo | [`docs/ADMIN_MFA_DEMO.md`](docs/ADMIN_MFA_DEMO.md) |
| Sécurité | `docs/SECURITE.md` |
| API | `docs/API.md` |
| Score de compatibilité | `docs/SCORE_COMPATIBILITE.md` |
| Fonctionnement de l’administration | `docs/FONCTIONNEMENT_ADMIN.md` |

---

## Licence / contexte

Projet pédagogique ENSA Tétouan. Limites de sécurité : `docs/SECURITE.md`.
