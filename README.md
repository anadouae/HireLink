# HireLink

HireLink est une application web de gestion du recrutement. Elle a quatre espaces : candidat, recruteur, administrateur et expert (formateur).

Ce document explique comment installer le projet, le lancer et le tester.

Quelques points à savoir avant de commencer :

- L'application tourne uniquement en local, elle n'est pas hébergée en ligne.
- Le paiement par carte est simulé. Rien n'est débité et aucun numéro de carte n'est gardé.
- Sans serveur SMTP, aucun e-mail n'est envoyé. Les codes OTP et les liens de sécurité s'affichent dans la console du backend.
- Sans clé d'IA externe, les analyses passent par un calcul local de remplacement.
- Tous les comptes et toutes les données de démonstration sont fictifs.
- Le projet a été testé sous Windows. Les scripts de lancement sont des fichiers `.bat`.

---

## Démarrage rapide

Si tout est déjà installé (voir la partie 1), il suffit de :

1. démarrer MySQL dans XAMPP (bouton Start sur la ligne MySQL) ;
2. cloner le projet : `git clone https://github.com/anadouae/HireLink.git` ;
3. dans une fenêtre `cmd`, lancer `scripts\LANCER-BACKEND-DEMO.bat` et attendre `Started HireLinkApplication` ;
4. dans une deuxième fenêtre `cmd`, lancer `scripts\LANCER-FRONTEND.bat` ;
5. ouvrir `http://localhost:5500/` et se connecter avec un compte de la partie 5.

Les parties suivantes détaillent chaque étape.

---

## 1. Ce qu'il faut installer

| Outil | Version | Pourquoi |
|---|---|---|
| JDK | 21 ou plus | lancer le backend (Spring Boot) |
| Maven | 3.9 ou plus | compiler et lancer le backend |
| XAMPP (MariaDB 10.4+) ou MySQL 8 | | base de données |
| Python | 3.x | servir le frontend |
| Chrome, Edge ou Firefox | | utiliser l'application |
| Git | | cloner le dépôt |
| Node.js 18+ | | seulement pour les tests Playwright (facultatif) |

---

## 2. Récupérer le projet

```bat
cd /d C:\
git clone https://github.com/anadouae/HireLink.git
cd HireLink
```

Les commandes de ce document partent du principe que le projet est dans `C:\HireLink`.

---

## 3. La base de données

Il n'y a rien à importer. Au premier lancement du backend, si la base `hirelink_demo` n'existe pas, l'application :

1. la crée avec ses 76 tables ;
2. la remplit avec des données de démonstration : 134 comptes, 44 organisations, 162 offres et 213 candidatures ;
3. n'écrit jamais dans la base officielle `hirelink`.

Si la base existe déjà, elle n'est pas modifiée. La seule condition est que MySQL soit démarré dans XAMPP.

Quand le remplissage est terminé, la console du backend affiche une ligne qui commence par `Base de démonstration hirelink_demo créée et remplie`. Ça prend quelques secondes et ça n'arrive qu'une fois.

Pour vérifier le contenu de la base après le premier démarrage :

```bat
C:\xampp\mysql\bin\mysql.exe -uroot hirelink_demo -e "SELECT COUNT(*) FROM users; SELECT COUNT(*) FROM job_offers; SELECT COUNT(*) FROM applications;"
```

On doit obtenir 134, 162 et 213.

Si votre MySQL root a un mot de passe, tapez ceci dans la fenêtre du backend avant de lancer le script :

```bat
set HIRELINK_DEMO_DB_PASSWORD=votremotdepasse
```

---

## 4. Lancer l'application

Il faut deux fenêtres `cmd`.

### Fenêtre 1 : le backend (port 8081)

```bat
cd /d C:\HireLink
scripts\LANCER-BACKEND-DEMO.bat
```

Attendez la ligne `Started HireLinkApplication` (environ une minute la première fois). Ouvrez ensuite `http://127.0.0.1:8081/api/v1/health` dans le navigateur. La réponse doit contenir `"status":"UP"` et `"connected":true`.

Ce script utilise le profil `demo` : base `hirelink_demo`, données de démonstration, codes OTP dans la console, double authentification admin désactivée, synchronisations externes désactivées.

N'utilisez pas `scripts\LANCER-BACKEND.bat`, il vise la base officielle `hirelink`.

Si vous préférez la commande directe :

```bat
cd /d C:\HireLink\backend
mvn spring-boot:run "-Dspring-boot.run.profiles=demo"
```

### Fenêtre 2 : le frontend (port 5500)

```bat
cd /d C:\HireLink
scripts\LANCER-FRONTEND.bat
```

Ou à la main : `cd /d C:\HireLink\frontend` puis `py -m http.server 5500`.

### Adresses utiles

| Page | Adresse |
|---|---|
| Accueil | http://localhost:5500/ |
| Connexion | http://localhost:5500/auth.html?mode=login |
| Inscription | http://localhost:5500/auth.html?mode=register |
| Documentation de l'API (Swagger) | http://127.0.0.1:8081/swagger-ui.html |

Ouvrez toujours le site avec `http://localhost:5500/...` et jamais en double-cliquant sur un fichier (`file:///`). Dans ce cas les appels à l'API et les passkeys ne marchent pas.

---

## 5. Comptes de test

Tous ces comptes existent dans `hirelink_demo`.

| E-mail | Mot de passe | Rôle |
|---|---|---|
| admin@hirelink.ma | Admin123! | Administrateur |
| n.bennani@atlasdigital.ma | Recruteur123! | Créateur de l'organisation Atlas Digital |
| recruteur@hirelink.ma | Recruteur123! | Recruteur simple chez Atlas Digital |
| recrutement.ocpgroup@hirelink.ma | Recruteur123! | Créateur de l'organisation OCP Group |
| pro.recruteur@hirelink.test | TestPro2026! | Recruteur avec la formule Pro |
| gratuit.recruteur@hirelink.test | TestPro2026! | Recruteur avec la formule Gratuit |
| expert.demo@hirelink.test | ExpertDemo2026! | Expert |
| expert.e2e.20261203@hirelink.test | ExpertDemo2026! | Deuxième expert (pour vérifier que chacun ne voit que ses données) |
| s.elamrani@gmail.com | Candidat123! | Candidat (compte principal pour les tests) |
| y.idrissi@outlook.com | Candidat123! | Deuxième candidat |
| a.tazi@gmail.com | Candidat123! | Candidat |
| o.fassi@gmail.com | Candidat123! | Candidat |
| i.chraibi@gmail.com | Candidat123! | Candidat |
| pro.candidat@hirelink.test | TestPro2026! | Candidat avec la formule Pro |
| gratuit.candidat@hirelink.test | TestPro2026! | Candidat avec la formule Gratuit |

Ces comptes sont préremplis dans la base. La règle des 12 à 64 caractères pour le mot de passe ne s'applique qu'à la création d'un nouveau compte.

---

## 6. Les rôles

| Rôle | Ce qu'il peut faire |
|---|---|
| Candidat | gérer son profil et son CV, chercher des offres, postuler, suivre ses candidatures et ses entretiens |
| Recruteur | gérer son organisation, publier des offres, traiter les candidatures, planifier des entretiens, gérer l'équipe |
| Administrateur | voir les statistiques, gérer les comptes et les organisations, modérer, consulter les factures et le journal |
| Expert | proposer des packs de préparation et des séances, suivre ses revenus (15 % de commission pour la plateforme, 85 % pour l'expert) |

Dans une organisation, il y a deux rôles : le Créateur (tous les droits) et le Recruteur (droits limités).

---

## 7. Comment tester

Backend et frontend doivent tourner. Commencez par ouvrir la page de connexion : http://localhost:5500/auth.html?mode=login

### 7.1 Connexion et inscription

**Se connecter.** Entrez `n.bennani@atlasdigital.ma` et `Recruteur123!`. Vous arrivez dans l'espace recruteur, avec l'organisation Atlas Digital.

**Créer un compte candidat.**

1. Allez sur la page d'inscription, choisissez Candidat, entrez un e-mail qui n'existe pas (par exemple `test.candidat.2026@gmail.com`), cochez les conditions et cliquez sur « Recevoir mon code ».
2. Comme il n'y a pas de SMTP, le code apparaît dans la console du backend, sur une ligne `HireLink OTP [REGISTER] pour ... → 123456`. Il est valable 15 minutes.
3. Saisissez le code et cliquez sur « Vérifier le code ».
4. Choisissez un mot de passe de 12 à 64 caractères (par exemple `Atlas-Vert-Soleil-2026`), confirmez-le, puis cliquez sur « Définir mon mot de passe et entrer ».
5. Vous arrivez dans l'espace candidat.

**Créer un compte recruteur.** Même écran, avec le rôle Recruteur. Une organisation est créée automatiquement (statut en attente, non vérifiée) et vous en êtes le Créateur. Le message « Entreprise non vérifiée » s'affiche, mais vous pouvez déjà publier une offre. Quand l'admin valide l'organisation (voir 7.5), le badge devient « Entreprise vérifiée ».

**Créer un compte expert.** Rôle Expert, puis remplir le dossier (présentation, spécialités, tarifs). Le dossier doit être validé par l'administrateur avant d'être visible par les candidats.

### 7.2 Parcours candidat

Compte : `s.elamrani@gmail.com` / `Candidat123!`

1. Accueil : offres recommandées et compteurs.
2. Profil (`app/candidate-profile.html`) : remplir l'identité, le téléphone, la ville, l'expérience, la formation, au moins 3 compétences techniques, une langue, un métier recherché et le lieu de travail souhaité. Une barre de progression sur 100 s'affiche (expérience 30, formation 15, compétences 15, identité 10, le reste 5 chacun).
3. Import du CV : un PDF avec texte sélectionnable ou un DOCX est analysé et les sections sont proposées en brouillon. Rien n'est enregistré avant votre validation. Un PDF scanné, une image ou un `.txt` sont refusés.
4. Recherche d'offres (`app/candidate.html`) : filtres par mot-clé, ville, contrat et source. Le commutateur « Correspond à mon profil » est réservé à la formule Pro : avec `gratuit.candidat@hirelink.test` il affiche « Découvrir Pro », avec `pro.candidat@hirelink.test` il filtre les offres compatibles à au moins 50 %. Le score ne sert qu'à aider, il n'accepte ni ne refuse personne.
5. Postuler, par exemple à l'offre n°1. Les étapes sont : offre, CV, lettre, situation, questions de l'offre (s'il y en a), envoi. La candidature apparaît ensuite dans « Mes candidatures » avec l'état « reçue ».
6. Suivi : états, historique, entretiens et notifications (cloche en temps réel). On peut aussi créer une alerte.
7. Suivre une organisation depuis sa fiche. Le compteur de followers augmente côté recruteur.

### 7.3 Parcours recruteur

Compte : `n.bennani@atlasdigital.ma` (Créateur) ou `recruteur@hirelink.ma` (Recruteur), mot de passe `Recruteur123!`.

1. Espace recruteur : tableau de bord, offres, candidatures, équipe, réglages.
2. Créer une offre avec l'assistant en cinq étapes : poste, conditions, profil recherché, pipeline, publication. Une fois publiée, l'offre passe « En ligne » et les candidats la voient.
3. Gérer la vie d'une offre : publier, dépublier, clôturer, prolonger la date limite, dupliquer, archiver. Le statut « Suspendue » est réservé à l'administration.
4. Pipeline (offres 1 à 5, qui appartiennent à Atlas Digital) : Reçues, Présélection, Shortlist, Entretien. Le serveur contrôle les transitions. Un refus demande un motif, les notes internes sont possibles et chaque changement est visible dans l'historique du candidat.
5. Planifier un entretien (date, heure, mode, lien ou lieu) depuis une candidature à l'étape Entretien ou depuis le calendrier. Le candidat le voit et reçoit une notification.
6. Équipe et entreprise : membres, rôles, fiche de l'entreprise. Seul le Créateur peut inviter, changer un rôle, mettre en pause ou transférer la propriété.

### 7.4 Droits dans l'équipe

Compte : `n.bennani@atlasdigital.ma` (Créateur).

1. Dans l'onglet équipe, « Inviter un membre » ne propose que le rôle Recruteur.
2. L'invitation est créée. Sans SMTP, elle est visible dans l'administration.
3. Changer un rôle, mettre en pause et transférer la propriété sont réservés au Créateur.
4. Test inverse : connectez-vous avec `recruteur@hirelink.ma`. Les actions d'administration de l'équipe n'apparaissent pas, et si on appelle l'API directement le serveur répond 403.
5. Départements : un recruteur rattaché à un département voit toutes les offres (un cadenas marque celles des autres départements) mais ne peut traiter que celles de son département. Sans département, il traite tout. Le Créateur traite tout.

### 7.5 Parcours administrateur

Compte : `admin@hirelink.ma` / `Admin123!` (en mode démo, la double authentification est désactivée, voir `docs/ADMIN_MFA_DEMO.md`).

1. Tableau de bord : statistiques sur les comptes, offres, candidatures, organisations et factures.
2. Comptes : recherche (par exemple `s.elamrani@gmail.com`), fiche, activation ou désactivation, export des données.
3. Organisations : examiner le dossier de vérification puis approuver, demander des corrections, refuser, suspendre ou rouvrir. Après approbation, le badge « Entreprise vérifiée » apparaît côté recruteur.
4. Offres signalées : suspendre une offre ou retirer le signalement.
5. Catalogue : accepter ou refuser les compétences et métiers proposés.
6. Factures et abonnements : factures PDF et abonnements.
7. Boîte d'envoi et journal d'audit : e-mails enregistrés (ils ne sont pas partis faute de SMTP) et historique des actions.
8. Plans et promotions : consultation.
9. Dossiers experts : valider ou refuser un expert en attente. Une fois validé, il devient visible côté candidat.

### 7.6 Parcours expert

Compte : `expert.demo@hirelink.test` / `ExpertDemo2026!`

1. L'espace expert montre les packs de préparation et les séances.
2. Un pack n'apparaît chez l'expert que lorsque le paiement a été validé. La base contient déjà des packs payés.
3. La commission de la plateforme est de 15 % et le net pour l'expert de 85 %.
4. On peut consulter les créneaux et les séances réservées.
5. Avec le second compte `expert.e2e.20261203@hirelink.test`, on vérifie que chaque expert ne voit que ses propres packs et séances.

### 7.7 Parcours qui mélangent plusieurs rôles

1. Candidature : `s.elamrani@gmail.com` postule chez Atlas Digital, `n.bennani@atlasdigital.ma` la voit dans « Reçues » et la passe en « Présélection », puis le candidat voit le nouvel état.
2. Entretien : planifié par le recruteur, il apparaît chez le candidat avec une notification.
3. Vérification : inscription d'un recruteur (7.1), approbation par l'admin (7.5), puis badge visible côté recruteur.
4. Catalogue : une compétence ou un métier proposé puis accepté par l'admin devient disponible dans la recherche.

### 7.8 Tests de sécurité

- **A. Mot de passe trop court** : moins de 12 caractères, il est refusé avec un message clair.
- **B. Mauvais mot de passe** : refusé, sans dire si l'e-mail existe.
- **C. Verrouillage** : après 5 échecs, le serveur répond 429 avec un en-tête `Retry-After` et bloque pendant environ 15 minutes. Redémarrer le backend remet le compteur à zéro.
- **D. Données d'un autre candidat** : connecté en candidat, changez dans l'URL de l'API l'identifiant d'une candidature qui n'est pas la vôtre. Réponse attendue : 403 ou 404.
- **E. Isolation entre organisations** :
  1. Récupérez un jeton avec `POST http://127.0.0.1:8081/api/v1/auth/login` et le corps `{"email":"recrutement.ocpgroup@hirelink.ma","password":"Recruteur123!"}`. Le jeton est dans le champ `accessToken`.
  2. Appelez `GET http://127.0.0.1:8081/api/v1/applications/by-offer/1` avec l'en-tête `Authorization: Bearer <jeton>`.
  3. L'offre 1 appartient à Atlas Digital, donc la réponse est 403 `Hors organisation (R02)`.
- **F. Double authentification TOTP** : activez-la dans les réglages de sécurité. Le code se calcule avec `python C:\HireLink\docs\outils\totp.py <CLE>`.
- **G. Passkey** : ajoutez-en une depuis `http://localhost:5500/...` (pas `file://`), puis reconnectez-vous avec.
- **H. Sessions et mot de passe oublié** : les appareils connectés sont listés et révocables dans les réglages. Le lien de réinitialisation du mot de passe s'affiche dans la console du backend (ligne `[MAIL sécurité — démonstration locale]`).
- **I. Fichier trop gros** : au-delà de 8 Mo, le serveur répond 413 « Fichier trop volumineux. »
- **J. Injection de script** : saisissez `<script>alert(1)</script>` dans un champ texte. Le texte doit s'afficher tel quel, sans exécuter de script.

---

## 8. Formules et paiement simulé

| Public | Formule | Prix |
|---|---|---|
| Recruteur | Gratuit | 0 MAD |
| Recruteur | HireLink Pro | 299 MAD par mois |
| Candidat | Gratuit | 0 MAD |
| Candidat | Pro | 49 MAD par mois |

Pour tester : connectez-vous avec `pro.recruteur@hirelink.test` (ou avec un autre compte Gratuit ou candidat), ouvrez l'écran d'abonnement, choisissez une formule et entrez une carte fictive. Un abonnement et une facture PDF sont créés en local, sans aucun débit réel. La facture se retrouve dans l'espace de facturation et chez l'administrateur.

---

## 9. Repartir d'une base vide et lancer les tests automatiques

### Recréer la base de démo

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File database\apply-migrations-demo.ps1 -Fresh
cd C:\HireLink\backend
mvn spring-boot:run "-Dspring-boot.run.profiles=demo"
```

L'option `-Fresh` ne supprime que `hirelink_demo`. Dans ce cas on obtient les comptes principaux seulement. Pour retrouver la base complète, supprimez-la puis relancez le backend démo, elle sera recréée et remplie :

```bat
C:\xampp\mysql\bin\mysql.exe -uroot -e "DROP DATABASE hirelink_demo"
```

### Tests du backend (JUnit)

```bat
cd /d C:\HireLink
scripts\LANCER-BACKEND-TEST.bat
```

Le script crée des schémas temporaires `hirelink_ci_tmp_*`, lance `mvn test`, puis les supprime. Il ne touche ni à `hirelink` ni à `hirelink_demo`.

### Tests navigateur (Playwright)

À lancer sur un environnement séparé (jamais sur les ports 5500 et 8081, ni sur la base `hirelink`). Les adresses par défaut sont `HL_FE=http://127.0.0.1:15500` et `HL_API=http://127.0.0.1:18081/api/v1`.

```bat
cd /d C:\HireLink\e2e
npm install
npx playwright test
```

---

## 10. En cas de problème

| Message ou symptôme | Cause probable | Solution |
|---|---|---|
| `'mysql' n'est pas reconnu` | le client MySQL n'est pas dans le PATH | utiliser le chemin complet `C:\xampp\mysql\bin\mysql.exe` |
| `Can't connect to MySQL server` | MySQL est arrêté | le démarrer dans XAMPP |
| `Access denied for user 'root'` | mot de passe root | `set HIRELINK_DEMO_DB_PASSWORD=...` avant de lancer le backend, ou ajouter `-p` aux commandes MySQL |
| `Unknown database 'hirelink_demo'` | le backend n'a jamais été lancé | lancer le backend démo, la base se crée toute seule |
| `Initialisation automatique de la base de démonstration impossible` | MySQL arrêté ou mot de passe root | démarrer MySQL et renseigner `HIRELINK_DEMO_DB_PASSWORD` si besoin |
| Port 8081 occupé | le backend tourne déjà | `Ctrl+C` dans sa fenêtre, ou `scripts\ARRETER-HIRELINK.bat` |
| Port 5500 occupé | le frontend tourne déjà | ouvrir `http://localhost:5500/` ou fermer l'autre fenêtre |
| Page blanche ou l'API ne répond pas | site ouvert en `file://` | passer par `http://localhost:5500/...` |
| Erreur `ddl-auto=validate` | le schéma ne correspond pas au code | supprimer `hirelink_demo` et relancer le backend, ou utiliser `-Fresh` |
| Erreur 429 à la connexion | 5 échecs de suite | attendre environ 15 minutes ou redémarrer le backend |
| Double authentification admin demandée | le backend n'est pas en profil démo | lancer `scripts\LANCER-BACKEND-DEMO.bat` |

---

## 11. Structure du projet

```
backend\    Spring Boot 3.3 (Java 21, Maven), API /api/v1, port 8081
frontend\   pages HTML, CSS et JS, port 5500
database\   migrations SQL et scripts (apply-migrations-demo.ps1)
docs\       documentation
scripts\    scripts .bat de lancement
e2e\        tests Playwright
```

La base préremplie est dans `backend\src\main\resources\db\HireLink_base_prefillee.sql`.

Il y a trois profils Spring :

- `demo` : base `hirelink_demo`, données de démonstration, codes OTP dans la console (`scripts\LANCER-BACKEND-DEMO.bat`) ;
- `realdb` : base officielle `hirelink`, demande une confirmation explicite (`scripts\LANCER-BACKEND.bat`) ;
- `prod` : sans données de démonstration.

Autres documents : `docs\API.md` (routes), `docs\SCORE_COMPATIBILITE.md` (calcul du score), `docs\ADMIN_MFA_DEMO.md` (double authentification admin).
