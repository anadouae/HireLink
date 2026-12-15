# HireLink — Guide d’installation Windows (professeur / clone GitHub)

**Objectif :** cloner le dépôt, démarrer l’API et le frontend, tester candidat / recruteur / admin **sans** fichiers secrets de l’auteur.

**Prérequis machine :** Windows 10/11, droits d’installation logicielle, port `3306` / `8081` / `5500` libres.

---

## 1. Logiciels à installer

| Outil | Version | Vérification |
|---|---|---|
| JDK | **21** ou plus | `java -version` |
| Apache Maven | 3.9+ | `mvn -version` |
| MySQL ou MariaDB | 8.x / 10.4+ (XAMPP OK) | service sur `3306` |
| Python | 3.x | `python --version` |
| Navigateur | Edge ou Chrome | — |

Git : [https://git-scm.com](https://git-scm.com).

---

## 2. Cloner le projet

```bat
cd %USERPROFILE%\Desktop
git clone https://github.com/anadouae/HireLink.git
cd HireLink
```

Ne copiez **pas** de dump SQL depuis une autre machine.

---

## 3. Base de données

1. Démarrez MySQL/MariaDB (XAMPP → Start MySQL).
2. Compte attendu par défaut : utilisateur `root`, **mot de passe vide**.
3. Si votre `root` a un mot de passe, fournissez `HIRELINK_REALDB_USERNAME` et `HIRELINK_REALDB_PASSWORD` dans le terminal de lancement :

```bat
set HIRELINK_REALDB_USERNAME=root
set HIRELINK_REALDB_PASSWORD=
REM voir le fichier d'identifiants local (non versionné, non servi par l'application) — renseigner HIRELINK_REALDB_PASSWORD, ou laisser vide si le compte MySQL n'a pas de mot de passe.
```

4. L’application officielle utilise la base existante `hirelink`. Vérifiez-la avec `scripts\INSTALL-DB.bat`, qui est en lecture seule. Elle n’est jamais créée ni réinitialisée automatiquement.
5. N’exécutez pas V000, `-Fresh`, `create-drop` ou `update` sur `hirelink`. V028 a été appliquée de façon additive après une sauvegarde complète. Les tests utilisent uniquement des schémas temporaires via `scripts\LANCER-BACKEND-TEST.bat`.


---

## 4. Secrets (optionnels pour la démo scolaire)

| Besoin | Action |
|---|---|
| Démo locale minimale | **Rien** — JWT auto-généré dans `backend/data/jwt.key` |
| E-mails SMTP | Variables `HIRELINK_MAIL_*` ou `application-local.properties` (voir GUIDE §5.1) |
| IA cloud | `HIRELINK_GEMINI_API_KEY` / Groq / Mistral — sinon repli local |
| Google Sign-In | `HIRELINK_GOOGLE_CLIENT_ID` |

**Ne committez jamais** `application-local.properties` ni `backend/data/`.

---

## 5. Lancer le backend (port 8081)

Dans une fenêtre `cmd.exe`, depuis la racine du dépôt :

```bat
set HIRELINK_REALDB_CONFIRMATION=I_CONFIRM_HIRELINK_REALDB
scripts\LANCER-BACKEND.bat
```

Le lanceur force le profil `realdb`, `ddl-auto=validate`, désactive le seed et les migrations de démarrage et affiche la base officielle. Les synchronisations autorisées démarrent en arrière-plan après le délai initial.

Contrôle : ouvrir [http://127.0.0.1:8081/api/v1/health](http://127.0.0.1:8081/api/v1/health) → `status: UP`.
Pour voir la base associée aux connexions MySQL actives :

```powershell
& 'C:\xampp\mysql\bin\mysql.exe' -u root -h 127.0.0.1 -P 3306 -e "SELECT ID, USER, DB, HOST, COMMAND FROM information_schema.PROCESSLIST WHERE DB IS NOT NULL;"
```

---

## 6. Lancer le frontend (port 5500)

Dans un **second** terminal :

```bat
scripts\LANCER-FRONTEND.bat
```

(équivalent : `py -m http.server 5500` lancé depuis le dossier `frontend`)

Ouvrir [http://127.0.0.1:5500/](http://127.0.0.1:5500/) (pas `file://`).

---

## 7. Comptes de démonstration (fixtures de test uniquement)

Mot de passe : voir le fichier d'identifiants local (non versionné, non servi par l'application). Ces comptes ne sont plus affichés dans l'application.

Ces comptes ne sont pas garantis dans la base officielle `hirelink`. Le seed reste désactivé sur l’application officielle.

| E-mail | Rôle |
|---|---|---|
| `candidat@hirelink.ma` | Candidat |
| `recruteur@hirelink.ma` | Recruteur (membre) |
| `n.bennani@atlasdigital.ma` | **Créateur** (facturation) |
| `admin@hirelink.ma` | Administrateur |

Détail : `docs/GUIDE_INSTALLATION_ET_TEST.md`.

---

## 8. Catalogue d’offres (Phase 3)

Les offres existantes de `hirelink` sont préservées. Les imports persistants autorisés Wadifa Info et Remote OK sont actifs; les boards ATS, fixtures Maroc et Jooble restent désactivés.

---

## 9. Arrêt

- Fenêtre backend : `Ctrl+C`
- Fenêtre frontend : `Ctrl+C`

---

## 10. Dépannage rapide

| Symptôme | Cause fréquente | Remède |
|---|---|---|
| `Access denied for user 'root'` | Mot de passe MySQL | `application-local.properties` |
| `Port 8081 was already in use` | Ancien Java | `netstat -ano \| findstr :8081` puis fin de processus |
| Page blanche / Failed to fetch | Mauvais hôte ou CSP | Utiliser `127.0.0.1:5500` et API `127.0.0.1:8081` |
| `403` devis billing en recruteur | Non-OWNER | Utiliser `n.bennani@atlasdigital.ma` |
| Grille offres vide (catalogue) | Seed non terminé / mauvais API | Attendre fin seed ; vérifier `GET /api/v1/catalog/offers` |

Guide long : `docs/GUIDE_INSTALLATION_ET_TEST.md`.
