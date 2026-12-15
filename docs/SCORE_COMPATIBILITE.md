# Score de compatibilité HireLink

Le score (0 à 100 %, entier) mesure la correspondance entre un profil candidat et une offre. Il sert **uniquement à trier**
(offres côté candidat, dossiers côté recruteur). Il ne refuse, n'avance et ne masque aucun dossier : chaque décision
reste humaine. Le calcul est local (aucune API externe, aucun crédit consommé) et se trouve dans
`backend/.../service/SkillMatchingService.java` (méthode `evaluate`).

## Critères et poids

| Critère | Poids | Mesure (ratio de 0 à 1) |
|---|---|---|
| Compétences obligatoires | 70 | part des compétences demandées (hors langues) présentes dans le profil |
| Expérience | 15 | même niveau = 1 ; un au-dessus = 0,9 ; deux ou plus au-dessus = 0,6 ; un en dessous = 0,5 ; deux ou plus en dessous = 0,1 |
| Langues | 10 | par langue : niveau ≥ demandé = 1 ; un niveau CECRL en dessous = 0,5 ; niveau non précisé dans le profil = 0,75 ; plus bas ou absente = 0 |
| Formation | 5 | diplôme enregistré au niveau demandé ou supérieur = 1 ; un niveau en dessous = 0,5 ; deux niveaux ou plus en dessous = 0 |
| Compétences appréciées | bonus 0 à 10 | (appréciées présentes / appréciées demandées) × 10 ; 0 si l'offre n'en précise aucune |

Les poids totalisent 100. Le lieu, le mode de travail, le salaire et le type de contrat ne sont **pas notés** :
le lieu et le mode de travail restent affichés comme condition, à titre d'information.

Normalisation : les compétences passent par le référentiel (`skills-catalog.json`) :
synonymes (JS = JavaScript, Spring = Spring Boot), accents, casse et fautes de frappe légères. Niveaux d'expérience
du profil : Stagiaire 0, Junior 1, Confirmé 2, Senior 3, Lead/Manager 4 ; de l'offre : Aucune 0, Débutant 1,
Confirmé 2, Senior 3, Expert 4. Quand aucun niveau n'est saisi, l'expérience est estimée depuis les dates des
expériences enregistrées (périodes qui se chevauchent fusionnées). La formation est estimée depuis le diplôme
enregistré dans le parcours ou les sections CV confirmées.

## Règles

0. **Disponibilité** : le score n'est calculé que si le candidat a au moins une donnée confirmée (compétence, langue,
   expérience ou formation enregistrée) et si l'offre précise au moins un critère noté (compétences obligatoires,
   langues, expérience ou formation). Sinon l'interface affiche « Non calculé ». Un CV déposé ne suffit pas : les
   informations extraites n'entrent dans le profil qu'après confirmation. Un score valide de 0 % reste affiché.
1. **Renormalisation** : un critère que l'offre ne précise pas (pas de langue, pas de formation…) est retiré,
   et les poids restants sont ramenés à 100. L'offre n'est pas pénalisée pour ce qu'elle ne demande pas.
2. **Information absente du profil** : un critère demandé mais non renseigné compte pour 0 et affiche « Profil incomplet »
   avec les critères concernés. Il n'obtient pas de points neutres.
3. **Bonus des compétences appréciées** : ajouté après la renormalisation ; le total ne dépasse jamais 100.
4. Score = min(100, Σ (poids × ratio) / Σ poids applicables × 100 + bonus), **arrondi à l'entier**.
5. **Catégories** : Forte 80 à 100 · Bonne 60 à 79 · Partielle 40 à 59 · Faible 0 à 39 · « Non calculé » sans score.
6. **Moins de la moitié des compétences obligatoires** couvertes : le score n'est pas plafonné, mais la catégorie affichée
   est **au plus Partielle** (un score sous 40 reste Faible). L'API expose `requiredCoverage` (en %) et
   `requiredCoverageBelowHalf` pour que l'interface applique cette règle.
7. Le filtre « Offres qui correspondent à mon profil » retient les offres dont le score est ≥ 50 %.
8. `applications.match_score` est le score figé au dépôt. Il n'est pas recalculé : les candidatures déposées avant ce
   changement gardent la valeur de l'ancien calcul. La lecture expose aussi le score actuel, recalculé avec les règles
   ci-dessus. Le détail (compétences couvertes / manquantes) n'est pas stocké : il est redérivé à la demande.

Ce score est une **correspondance avec les critères de l'offre** : une aide au tri, pas une décision.

## Exemples (données de démo)

**Sara El Amrani × « Développeur Full-Stack Java » (Atlas Digital)**. La formation n'est pas précisée par l'offre :
le total des poids applicables est 95.

| Critère | Ratio | Points |
|---|---|---|
| Obligatoires (Java, Spring Boot, MySQL, REST, Git : 5/5) | 1 | 70 |
| Langues (Anglais B1 demandé, B2 au profil) | 1 | 10 |
| Expérience (Junior pour un poste Confirmé : un niveau en dessous) | 0,5 | 7,5 |
| Formation | — | Retirée : l'offre ne la précise pas |
| Sous-total renormalisé | | 87,5 / 95 × 100 = 92,1 |
| Bonus appréciées (React, Docker : 2/2) | | + 10 |
| **Total** | | min(100 ; 102,1) = **100 %**, catégorie Forte |

**Sara × « Consultant Java »**. L'offre ne précise ni compétences appréciées, ni formation, ni langue : le total des
poids applicables est 85. Obligatoires 2/3 → 70 × 0,667 = 46,7 ; expérience même niveau → 15.
Score = (46,7 + 15) / 85 × 100 = 72,5 → **73 %**, catégorie Bonne. L'interface affiche les poids renormalisés (82 %, 18 %).

**Moins de la moitié des obligatoires** : un profil qui couvre 2 compétences obligatoires sur 5, au bon niveau
d'expérience, avec la seule compétence appréciée : (70 × 0,4 + 15) / 85 × 100 = 50,6 ; + 10 de bonus = **61 %**.
Le score n'est pas plafonné, mais la catégorie affichée est **Partielle** et non Bonne.

## Où le voir

- Candidat : détail d'une offre, bloc « Pourquoi ce score ? » ; Mes candidatures, lien « Voir le détail du score ».
- Recruteur : Pipeline, bouton « Dossier », section Candidature (critères, poids, compétences présentes et manquantes).
- Recruteur, création ou modification d'une offre : champ « Compétences appréciées (facultatif) ».
