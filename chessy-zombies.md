# Chessy Zombies

Un RPG au tour par tour, sans fin. Chaque personne du foyer a un héros, à rendre toujours plus fort. Des zombies attaquent la maison par vagues ; plus le foyer progresse, plus ils sont forts et nombreux.

On joue sur son téléphone, seul et même hors de la maison, ou à plusieurs en temps réel quand on est relié. L'écran central montre les héros et le niveau du foyer, et valide les gains.

## Fichiers

```
socle/src/main/kotlin/maison/jeux/chessy/   règles, sans écran ni réseau
  Combat.kt          rôles, zombies, compétences, tour par tour
  Heros.kt           maîtrises, équipement, boutique, nouveau jour
  Affrontements.kt   défense par vagues, duel, combat rejoué
  Talents.kt         garçon ou fille, arbre de talents
  Effets.kt          bonus et malus des tâches de la maison
  Parties.kt         combats à plusieurs, pas après pas
  Chessy.kt          données partagées, demandes, échanges, ArbitreChessy
app/src/main/kotlin/maison/app/jeux/chessy/  écrans
  ChessyApp.kt       module, pages du jeu, tableau de l'écran central
  Portail.kt         accueil en plein écran, expédition, coffre, foyer, remise à zéro
  PreparerCombat.kt  choix du rôle, de l'équipe et de l'adversaire
  APlusieurs.kt      invitations et salle d'attente
  EcranCombat.kt     scène, animations, commandes, bilan
  FicheHeros.kt      stats, inventaire, boutique
  Talents.kt         arbre de talents
  Salon.kt           échanges d'équipement entre joueurs
dessins/heros_chessy.py                     dessin des huit héros, avec Blender
dessins/picazombie_chessy.py                Mme Picazombie, la galette et le coffre
```

## Données

| Type | Destinataire | Contenu |
| --- | --- | --- |
| `chessy` | tous | un héros par personne, écrit par l'écran central seulement |
| `chessy_echange` | tous | un échange d'équipement, écrit par l'écran central seulement |
| `chessy_bourse` | tous | les pièces de toute la famille |
| `chessy_partie` | tous | un combat à plusieurs : invités, réponses, héros au départ, fin |
| `chessy_pas` | tous | les gestes de ce combat, dans l'ordre |
| `chessy_partie_ordre` | écran central | demande pour un combat à plusieurs, ni gardée ni diffusée |
| `chessy_ordre` | écran central | demande d'un joueur, ni gardée ni diffusée |

Un combat est entièrement décidé par la graine du héros et les gestes du joueur. Le téléphone n'envoie que ces gestes ; l'écran central rejoue le combat et calcule lui-même les gains. Hors ligne, les demandes attendent et le téléphone applique déjà les mêmes règles : il montre le bon héros sans attendre.

À plusieurs, chaque téléphone joue le même combat à partir de la partie et de ses pas. Un geste n'est montré qu'une fois revenu de l'écran central, qui vérifie que c'est bien le tour de cette personne (`Conduite`). À la fin, chacun demande sa part (`Encaisser`), calculée en rejouant le combat de son côté, sur ses propres combats du jour.

Il faut la version 12 de la liaison sur l'écran central. Avec un écran plus ancien, les demandes restent sur le téléphone.

## Règles

- 5 combats par jour rapportent : 3 défenses et 2 duels. Les combats manqués se gardent deux jours. Ensuite, on joue sans gain.
- Le niveau du foyer est la moyenne des héros actifs depuis 14 jours. Un héros trop faible est relevé à 80 % de cette puissance pendant une défense.
- Zombies par héros : 1 jusqu'au niveau 29, puis 2, 3 à partir de 60, 4 à partir de 90. Un Colosse vient toutes les 8 vagues.
- Un héros en retard sur le plus avancé gagne moitié plus d'expérience.
- Duel : puissance égalisée, une seule stat travaillée, moitié moins d'expérience en cas de défaite, rien en cas d'abandon.
- Garçon ou fille : choisi une seule fois, sans effet sur la force. Un héros créé avant ce choix le fait à sa prochaine visite.
- Talents : une branche par rôle, à peu près un point par niveau. Les points viennent des maîtrises seulement, jamais de l'équipement, pour qu'un objet prêté n'en donne pas. Un point placé ne se reprend pas. Un talent n'agit que dans son rôle.
- Changer de rôle en combat garde le tour et la part de PV, et rend une énergie. Il faut attendre le troisième tour pour changer encore. Les vagues font monter l'arme du rôle tenu à leur fin.
- Bourse commune : tous les gains y vont, tous les achats en sortent. `Heros.pieces` ne sert que pendant le calcul d'une demande. La première écriture réunit les pièces que chacun avait avant.
- À plusieurs : défense, arène ou Mme Picazombie, de 2 à 4 joueurs. L'hôte invite et lance ; une invitation s'oublie après 15 minutes. À l'arène, face à face ou ensemble contre l'application. L'hôte décide entre deux vagues. Après 45 secondes sans réponse, l'application joue ce tour. Un joueur parti est joué par l'application et garde sa part. Une seule partie à la fois par personne.
- Tâches de la maison : une tâche faite donne +10 % aux stats choisies par un administrateur, de 24 heures à 2 semaines ; oubliée par une personne présente, −10 % le lendemain jusqu'à ce qu'elle soit faite. Les effets s'ajoutent, entre −30 % et +50 %. Ils valent pour les combats commencés pendant ce temps. Une tâche pour tout le monde compte pour tous les héros.
- Échange : l'objet proposé quitte le sac et attend dans l'échange. L'autre accepte ou refuse, puis celui qui a proposé récupère ce qui lui revient. Personne ne modifie le héros d'un autre : ses combats joués hors de la maison peuvent encore être en route. Une réponse arrivée trop tard est sans effet, mais compte comme une demande.
- Expédition : 1 à 12 heures hors de la maison, comptées par l'horloge de l'écran central. Rien d'autre n'est possible avant d'avoir ouvert le coffre : un objet au hasard et (3 à 6) × (10 + niveau) pièces pour 12 heures, en proportion pour moins. Objet commun sous 3 heures, peu commun au plus sous 6, rare au plus sous 9. En janvier, au départ ou à l'ouverture, une galette des rois une fois sur deux pour 12 heures, en proportion pour moins.
- Galette : +10 % à toutes les stats pour les combats commencés dans les 10 minutes, jusqu'à la fin du combat. Une à la fois. Les galettes se gardent après janvier.
- Mme Picazombie : un essai par personne et par jour, sans réserve, à quatre. Réglée pour être battue deux fois sur trois environ. Victoire : objet rare ou mieux, 3 × (10 + niveau du foyer) pièces et l'expérience de trois vagues. Défaite : la moitié de l'expérience. Abandon : rien.
- Remise à zéro : réservée à un administrateur, ou à tous s'il n'y en a aucun. Les héros sont vidés et non supprimés, parce qu'une fiche supprimée ne revient jamais.
- Aucun achat en argent réel. Le jeu ne commande aucun appareil de la maison.

## Essais

`ChessyTest` (règles, équilibre, combats rejoués), `ChessyPartageTest` (vraie liaison chiffrée, retour après coupure), `EcransChessyTest` (écrans), `TachesTest` et `EcransTachesBonusTest` (bonus, malus, validation).

## Pas encore fait

- Colosse de la semaine, atelier, ensembles d'armure, effets uniques des objets légendaires.
