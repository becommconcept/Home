# Jeux à plusieurs

Trois jeux de 2 à 6 joueurs partagent le même socle : la [bataille navale](bataille-navale.md), « Guerre de Territoires » et « Qui a posé la Bombe ? ». L'écran central montre la partie à tous, chaque joueur agit en secret depuis son téléphone, et l'écran central seul applique les règles.

## Fichiers

```
socle/src/main/kotlin/maison/jeux/        règles, sans écran ni réseau
  commun/Seance.kt            Seance, Salle, Etape, codes et droits
  commun/Jeu.kt               Jeu (accès aux parties), Demande (contrats), JeuEnSalle
  commun/Arbitrage.kt         ArbitreSalle : autorité, masquage, remise des secrets
  commun/Scores.kt            Scores et ArbitreScores : résultats et tableau de la semaine
  commun/Votes.kt             vote des autres joueurs quand une partie en cours est recommencée
  territoires/Carte.kt        dessin des cartes
  territoires/Territoires.kt  modèles et règles
  bombe/Bombe.kt              modèles et règles
app/src/main/kotlin/maison/app/jeux/      écrans
  commun/AccueilJeux.kt       page « Jeux » : logos, parties en cours, tableau des scores
  commun/JeuApp.kt            liste des parties, salon, réglages, menu Recommencer et Supprimer
  commun/{Ambiance,Elements,Sons}.kt
  territoires/{TerritoiresApp,CarteTerritoires,TerritoiresCentral,TerritoiresTelephone}.kt
  bombe/{BombeApp,PlanBombe,BombeCentral,BombeTelephone}.kt
```

La bataille navale utilise le même `Jeu` et le même `Arbitrage`, avec ses propres demandes.

## Données

| Demandé | Dans le code | Rôle |
| --- | --- | --- |
| `GameSession` | `Seance` | `id` (gameId), code, créateur, version, coup, étape, échéance |
| `LobbyState` | `Salle` | identité et joueurs ; avec les réglages, tout ce qui survit à un recommencement |
| `matchVersion` | `Seance.version` | augmente à chaque recommencement |
| `RealtimeRepository` | `Jeu<P>` | lecture et demandes, sur la liaison chiffrée de la maison |
| `restartGame`, `deleteGame` | `Jeu.recommencer`, `Jeu.supprimer` | |
| `PASS_TURN` | `Jeu.passer` | avance sans attendre les absents |
| `HostScreen`, `PlayerScreen` | fichiers `…Central.kt`, `…Telephone.kt` | |

Chaque jeu a quatre types de données, rangés par identifiant de partie :

| Type | Destinataire | Contenu |
| --- | --- | --- |
| `<jeu>` | tous | partie masquée |
| `<jeu>_prive` | un seul joueur | ses ordres, son stock, son carnet |
| `<jeu>_secret` | personne | partie complète, qui ne quitte pas l'écran central |
| `<jeu>_ordre` | écran central | demande d'un joueur, ni gardée ni diffusée |

## Demandes

L'auteur vient de la liaison, jamais du message. Une demande interdite, impossible ou tardive est sans effet.

| Demande | Permise à |
| --- | --- |
| `Creer`, `Rejoindre` | tout téléphone ; `Creer` aussi à l'écran central |
| `Regler`, `Passer` | créateur, écran central |
| `Supprimer` | créateur, écran central ; tout joueur une fois la partie lancée |
| `Lancer` | tout joueur inscrit, écran central |
| `Jouer(version, coup, action)` | joueur de la partie |
| `Recommencer(version)` | créateur, écran central ; tout joueur une fois la partie finie |
| `Quitter(version, qui)` | soi-même ; créateur et écran central pour un autre |
| `Echeance` | écran central |

Actions : `ActionTerritoires.Valider(plan)` et `Reprendre` ; `ActionBombe.Agir(choix)`, `Reprendre` et `Voter(accuse)`.

`version` et `coup` rendent une demande sans effet la seconde fois : un téléphone peut la renvoyer après une coupure.

## Une seule partie à la fois

La règle vaut pour chaque jeu, échecs compris, et pour un même groupe de joueurs présents. L'écran central refuse `Lancer` et `Recommencer` tant que ce groupe a une partie en cours (`Jeu.jumelle`), et refuse un second salon à qui en attend déjà un (`Jeu.enAttente`) ; les écrans proposent d'ouvrir la partie existante. Aux échecs, `Echecs.commencer` rend la partie en cours. Deux joueurs sans nom ne sont pas limités. Limite connue : deux téléphones hors ligne au même instant peuvent créer chacun une partie d'échecs.

## Tableau des scores

Victoire 3 points, nul ou égalité en tête 1 point, défaite 0, tous jeux confondus, du lundi au dimanche. `ArbitreScores` note chaque résultat sur l'écran central quand la partie finit (type `score`, un seul par partie et par version). Un résultat reste quand sa partie est supprimée ou recommencée. Quitter ou supprimer une partie en cours est une défaite : à deux, l'autre gagne ; à plus, une suppression ne compte pas pour les autres. Ne comptent pas : une partie supprimée sur l'écran central, qui ne sait pas qui le touche, une bataille navale encore au placement, et une partie d'échecs où chacun n'a pas encore joué. Une partie contre un joueur sans nom n'est pas comptée, ni celles finies avant l'arrivée du tableau.

Recommencer une partie en cours n'est une défaite que si plus de la moitié des autres joueurs le votent (`Votes`, type `score_vote`, réponses en `score_ordre`). La partie repart sans attendre le vote. Les effets sont ceux d'une suppression. Un vote reste ouvert un jour ; sans majorité, rien n'est compté. Aucun vote si l'écran central recommence.

## Guerre de Territoires

`SALON` → `ORDRES` → `RESOLUTION` → `ORDRES`… → `FINIE`

- Carte de 12, 15, 18, 21 ou 24 secteurs selon le nombre de joueurs, différente à chaque partie.
- Renforts par tour : 3, plus 1 pour 3 secteurs tenus. 4 ordres au plus, vers un secteur voisin, ennemi (attaque) ou à soi (renfort). Une troupe reste toujours sur place.
- Tous les ordres sont joués ensemble. Deux armées qui se croisent se heurtent et perdent autant de troupes. Plusieurs assaillants se battent d'abord entre eux.
- Il faut être strictement plus nombreux que la garnison pour prendre un secteur. Aucun hasard dans les combats.
- Un joueur sans secteur reste en jeu : il envoie 2 troupes par tour au joueur de son choix.
- Fin : majorité des secteurs (par défaut), élimination ou chrono. À la majorité, le plus grand territoire gagne après 12 tours, sinon une partie équilibrée ne finirait pas.

## Qui a posé la Bombe ?

`SALON` → `ACTIONS` → `RESOLUTION` → (`VOTE` → `VERDICT`, une fois par explosion) → `ACTIONS`… → `FINIE`

- 9 manches. Chacun a 2 bombes, 2 leurres et 2 désamorçages ; le scanner et l'observation sont illimités.
- Une bombe et un leurre affichent la même minuterie de 3 manches. À zéro, la bombe détruit la zone, le leurre s'éteint.
- Le scanner dit si l'engin est une bombe et donne deux suspects, dont l'auteur. Scanner de nouveau n'apprend rien de plus.
- Indices publics limités : scanners utilisés, désamorçages, et un témoin par manche qui nomme trois suspects (dès 4 joueurs).
- Après une explosion, l'auteur est démasqué si plus de la moitié des autres l'accusent.
- Les points qui trahiraient un joueur restent cachés jusqu'à la fin, où tout est dévoilé.
- À deux, « L'Inconnu », joué au hasard par l'écran central, garde un doute sur l'auteur.

## Absents et coupures

Le premier joueur qui valide lance le compte à rebours des autres (90 s ou 60 s, réglable). Une partie que personne ne joue ne tourne donc pas seule. Le créateur et l'écran central peuvent aussi passer le tour. Un téléphone qui revient retrouve la partie, ses ordres et son carnet.

## Limites

- L'identité est celle du profil choisi sur le téléphone. Une personne qui prend le profil d'une autre sur son téléphone verrait son jeu secret.
- L'écran central et les téléphones doivent avoir la version 6 de la liaison. Avec un écran central plus ancien, le téléphone garde ses demandes et le dit.
- L'application est en portrait. La disposition en largeur existe et sert si ce verrou est retiré.

## Liste de tests

Automatiques : `TerritoiresTest`, `BombeTest` (règles), `JeuxPartageTest` (vraie liaison chiffrée entre un écran central et plusieurs téléphones), `EcransNouveauxJeuxTest` (écrans).

À la main, sur de vrais appareils, l'écran central mis à jour en premier :

**Plusieurs parties**
- [ ] Créer une partie de chaque jeu ; les codes diffèrent et chaque partie avance seule.
- [ ] Avec les mêmes joueurs, une seconde partie du même jeu ne peut pas être lancée.
- [ ] Deux parties du même jeu avec des groupes différents : aucun ordre ne passe de l'une à l'autre.
- [ ] Rejoindre à 2 puis à 6 joueurs ; un septième est refusé.
- [ ] Partie créée sur un téléphone ou sur l'écran central : tout inscrit la lance de son téléphone.
- [ ] La partie lancée s'ouvre sur l'écran central ; une seule notification par invitation et par tour.

**Recommencer et supprimer**
- [ ] Recommencer pendant un tour : même code, mêmes joueurs, plus aucun ordre, engin ni point.
- [ ] Valider sur un téléphone hors ligne, recommencer, puis le reconnecter : l'ancien ordre est ignoré.
- [ ] Supprimer demande une confirmation, puis la partie disparaît partout, même sur un téléphone reconnecté plus tard.
- [ ] Un joueur qui n'est pas le créateur peut supprimer la partie lancée, mais pas passer le tour. Une personne qui n'y joue pas ne peut rien.

**Reconnexion Android**
- [ ] Couper le Wi-Fi 30 secondes pendant un tour : l'écran le dit, puis la partie reprend.
- [ ] Verrouiller le téléphone, changer d'application, fermer Maison : les ordres validés et le carnet reviennent.
- [ ] Redémarrer l'écran central en pleine partie : elle reprend au même tour.
- [ ] Quitter en cours de partie : les autres continuent sans attendre.
- [ ] Laisser un joueur inactif : le tour avance à la fin du compte à rebours.

**Triche**
- [ ] L'écran central ne montre jamais un ordre, un auteur ni la nature d'un engin avant la résolution.
- [ ] Bombe et leurre sont identiques sur l'écran central et chez les autres.
- [ ] « Cacher mon jeu » masque le carnet et les engins sur le téléphone.
- [ ] Les notifications ne révèlent aucun secret.

**Confort**
- [ ] Lire le plateau à 3 mètres, de jour et le soir.
- [ ] Jouer un tour complet d'une main.
- [ ] Couper le son et les vibrations.
