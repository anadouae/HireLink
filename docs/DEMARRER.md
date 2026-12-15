# HireLink — Démarrer (installation vérifiée)

Guide destiné au professeur / jury. Comptez environ 10 à 15 minutes la première fois (Java, Maven et XAMPP déjà installés ; la première compilation Maven est plus longue).

## Prérequis

| Outil | Version |
|-------|---------|
| Java | 21+ |
| Maven | 3.9+ |
| Base de données | XAMPP (MariaDB 10.4+) ou MySQL 8 |
| Navigateur | Chrome / Edge / Firefox |
| Python | 3.x (pour servir le frontend) |

## Pas à pas

1. Récupérer le dépôt (clone Git ou archive fournie).
2. `scripts\VERIFY-PREREQS.bat`, puis démarrer **MySQL** dans le panneau XAMPP.
3. Utiliser uniquement la base officielle existante `hirelink`; ne la créez pas, ne la réinitialisez pas et ne lancez pas V000.
4. Terminal 1 : définir la confirmation puis lancer `scripts\LANCER-BACKEND.bat` :
   ```bat
   set HIRELINK_REALDB_CONFIRMATION=I_CONFIRM_HIRELINK_REALDB
   scripts\LANCER-BACKEND.bat
   ```
   Le profil `realdb` applique `ddl-auto=validate`, sans seed ni migration au démarrage.
5. Attendre `Tomcat started` sur le port configuré (`HIRELINK_PORT`, défaut 8081).
   Contrôlez la base connectée avec :
   ```bat
   C:\xampp\mysql\bin\mysql.exe -u root -h 127.0.0.1 -P 3306 -e "SELECT ID, USER, DB, HOST, COMMAND FROM information_schema.PROCESSLIST WHERE DB IS NOT NULL;"
   ```
6. Terminal 2 : `scripts\LANCER-FRONTEND.bat` (équivalent : `py -m http.server 5500` depuis `frontend`)
   Ouvrir `http://127.0.0.1:5500`
7. Pour les tests automatisés, lancer `scripts\LANCER-BACKEND-TEST.bat`; il crée puis supprime les schémas temporaires. Ne jamais pointer les tests vers `hirelink`.

## Arrêt

`scripts\ARRETER-HIRELINK.bat` — n’arrête que les processus à l’écoute sur les ports HireLink (8081 et 5500 par défaut), repérés avec `netstat`.

## Limites honnêtes

- Sans SMTP : e-mails **journalisés** (statut LOGGED / hint SMTP_OFF) : ne pas présenter comme « envoyés ».
- Sans clé LLM : analyse en **repli local**.
- Paiement : démonstration, aucun débit réel.
