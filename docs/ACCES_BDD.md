# Accès à la base de données HireLink (MySQL)

## Connexion rapide

| Paramètre | Valeur |
|-----------|--------|
| Host | `localhost` |
| Port | `3306` |
| User | root |
| Password | _(vide)_ sur les installations locales |
| Database | `hirelink` |

> **Deux serveurs ne sont pas interchangeables.** `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe` (MySQL 8)
> et `C:\xampp\mysql\bin\mysql.exe` (MariaDB 10.4, cas de ce dépôt) n'ont ni les mêmes options ni le même
> comportement sur `ENUM`, les `utf8mb4_*` collations ou `DROP`/`CREATE`. Vérifiez lequel tourne réellement :
> `C:\xampp\mysql\bin\mysql.exe -uroot -e "SELECT VERSION;"`.

### MySQL Workbench
1. Nouvelle connexion → `localhost:3306` / POST / mot de passe vide  
2. Schéma **hirelink**  
3. Tables : `users`, `job_offers`, `applications`, `email_otps`

### Ligne de commande
```bat
C:\xampp\mysql\bin\mysql.exe -uroot hirelink
```

```sql
SHOW TABLES;
SELECT id, email, role, skills, sought_roles, preferred_locations FROM users;
SELECT id, title, published, response_sla_days, location FROM job_offers;
SELECT id, status, match_score, job_offer_id, candidate_id FROM applications;
```

### Protection de la base officielle

La base `hirelink` contient les données officielles. N’exécutez jamais `DROP DATABASE`, V000,
`create-drop` ou une réinitialisation sur elle. Les migrations officielles nécessitent une sauvegarde
complète, une autorisation explicite et une procédure additive. Pour les tests automatisés, utilisez
`scripts\LANCER-BACKEND-TEST.bat`, qui crée puis supprime des schémas temporaires isolés. Il ne touche
pas à `hirelink`.

## Comptes seedés

| Email | Mot de passe | Rôle |
|-------|--------------|------|
| `admin@hirelink.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | ADMINISTRATEUR |
| `recruteur@hirelink.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | RECRUTEUR (Salma Berrada, Atlas Digital) |
| `cabinet@atlasdigital.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | RECRUTEUR |
| `candidat@hirelink.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | CANDIDAT (Sara) |
| `youssef.data@hirelink.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | CANDIDAT |
| `amina.qa@hirelink.ma` | voir le fichier d'identifiants local (non versionné, non servi par l'application) | CANDIDAT |
| `nouveau@hirelink.ma` | *(OTP only)* | CANDIDAT |

## API / Swagger
- API : `http://localhost:8081`
- Swagger : **désactivé par défaut** (`hirelink.swagger.enabled=false`). Pour l'ouvrir en local :
  `HIRELINK_SWAGGER_ENABLED=true` puis `http://localhost:8081/swagger-ui.html`
- Front : `http://localhost:5500`

## « Code email » = quoi ?
Ce n’est **pas** une feature produit mystérieuse : c’est la **connexion sans mot de passe** (OTP).  
Sur l’écran login : bouton *« Se connecter avec un code reçu par e-mail »* → HireLink envoie un code à 6 chiffres.
Sans serveur SMTP configuré, le code n'apparaît dans la console que si l'exploitant l'a explicitement autorisé
(`-Dhirelink.otp.log-to-console=true`) ; c'est une option de démonstration, jamais le comportement par défaut.
