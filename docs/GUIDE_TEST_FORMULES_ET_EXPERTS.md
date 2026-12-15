# Guide de test — formules Gratuit / Pro et experts (30/11/2026)

Identifiants : `docs/COMPTES_DE_TEST.md` (aussi affichés dans Packs et experts en mode démonstration).

## 0. Préparer
1. Sauvegarder la base : `mysqldump -uroot hirelink > hirelink-avant-v036.sql`
2. Appliquer la migration : `mysql -uroot hirelink < database\migrations\V036__plans_free_pro_2026_11_30.sql`
   (obligatoire : le backend valide le schéma au démarrage). Retour arrière : `R036__plans_free_pro_2026_11_30.sql`.
3. Démarrer le backend comme d'habitude. Le journal affiche « Mode démonstration : comptes de test créés ou vérifiés ».
4. Un compte administrateur existant est nécessaire pour les étapes admin.

## 1. Recruteur Gratuit (gratuit.recruteur@hirelink.test)
- Publier des offres : la 21e du mois est refusée avec une invitation à passer à HireLink Pro.
- Candidatures : aucun score ni tri par compatibilité (masqués aussi côté serveur), note d'invitation au Pro.
- Mes offres : vues visibles ; l'interrupteur « Mettre en avant » ouvre l'offre Pro.

## 2. Recruteur HireLink Pro (pro.recruteur@hirelink.test)
- Offres illimitées.
- Candidatures : score visible, filtre « ≥ 80 % » par défaut (60 / 40 / tous), tri par compatibilité, badge Pro des candidats Pro.
- Mes offres : stock « 2 000 vues sponsorisées ce mois », interrupteur par offre, sans limite d'offres ni plafond par page.
  Une recherche candidat avec mots-clés affiche ces offres en tête avec « Mis en avant » et décompte le stock ;
  à 0, l'offre revient au classement normal sans badge.
- Crédits IA : 5 par semaine + 400 bonus par mois.

## 3. Candidat Gratuit (gratuit.candidat@hirelink.test)
- Aucun score, aucune « offre qui vous correspond » (tableau de bord : dernières offres publiées), invitation au Pro.
- Candidatures : pas de « Qui a vu ma candidature ». 5 crédits IA.

## 4. Candidat Pro (pro.candidat@hirelink.test)
- Score et offres correspondantes visibles ; alerte instantanée (cloche + e-mail si activé) à la publication d'une offre ≥ 60 %.
- Badge Pro sur ses candidatures ; « Qui a vu ma candidature » quand un recruteur ouvre le dossier.
- 500 crédits IA par mois.
- Abonnement : Paramètres → formule, paiement par carte (4242 4242 4242 4242, date future, 123) puis reçu.

## 5. Packs et experts (côté candidat, n'importe quel candidat)
1. Packs et experts : seuls les experts validés et publiés apparaissent ; un profil en attente ou refusé reste invisible.
2. Chaque fiche montre toujours la note : moyenne réelle, ou 3,0 / 5 avec « Nouveau · 0 avis » si aucun avis visible.
3. Filtre « Pack » : tri par pertinence pour ce pack ; « Trier par : Note » trie par étoiles.
4. « Voir le profil » : compétences, diplômes, langues, tarifs par pack, disponibilités, avis → « Réserver avec cet expert ».
   Ou bouton du pack sur la fiche, ou choix de l'expert dans la liste déroulante de la réservation.
5. Confirmer, puis paiement : numéro, titulaire, MM/AA, CVC, adresse ; toute saisie est acceptée ; reçu avec les 4 derniers chiffres
   (rien n'est envoyé ni conservé).
6. Se connecter avec l'expert choisi : la demande apparaît dans Demandes, il l'accepte ; le candidat choisit ensuite
   un créneau commun dans le planning (au moins 12 h à l'avance).

## 6. Expert et validation
1. S'inscrire avec le rôle Expert : les justificatifs sont demandés à l'inscription (pièce d'identité, diplôme ou
   certification, référence ou portfolio). Le profil reste « en cours de vérification » tant que l'administration n'a pas validé.
   Profil → Mes justificatifs permet d'ajouter ou retirer un document (lien ou PDF/JPG/PNG 5 Mo max).
2. Admin → Préparation et experts → Experts : colonne avec le nombre de justificatifs ; « Examiner et valider » ouvre
   les justificatifs et la checklist obligatoire (identité, qualification, expérience). Refuser exige une raison
   (contrôlé aussi côté serveur) ; chaque décision est enregistrée au journal d'audit
   (EXPERT_VERIFIED / EXPERT_VERIFICATION_REFUSED).
3. Après validation, l'expert apparaît chez les candidats et devient réservable. Un expert refusé ou en attente reste
   invisible et toute réservation qui le cible est refusée par le serveur. Une fois la séance terminée, le candidat
   peut laisser un avis, et l'expert y répondre depuis son espace.

## 7. Administration
- Abonnements et factures → Formules : Gratuit / Pro candidat, Gratuit / HireLink Pro entreprise (modifiables).
- Onglet « Abonnés Pro » : stock de vues sponsorisées par entreprise Pro, offres mises en avant, abonnés Pro candidat avec échéance et crédits du mois.
- Onglet « Conso IA » : crédits consommés par compte.
