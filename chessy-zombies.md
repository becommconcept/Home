# Chessy Zombies

Un RPG au tour par tour, sans fin. Chaque personne du foyer a un héros, à rendre toujours plus fort. Des zombies attaquent la maison par vagues ; plus le foyer progresse, plus ils sont forts et nombreux.

On joue sur son téléphone, même hors de la maison. L'écran central montre les héros et le niveau du foyer, et valide les gains.

## Fichiers

```
socle/src/main/kotlin/maison/jeux/chessy/   règles, sans écran ni réseau
  Combat.kt          rôles, zombies, compétences, tour par tour
  Heros.kt           maîtrises, équipement, boutique, nouveau jour
  Affrontements.kt   défense par vagues, duel, combat rejoué
  Talents.kt         garçon ou fille, arbre de talents
  Chessy.kt          données partagées, demandes, échanges, ArbitreChessy
app/src/main/kotlin/maison/app/jeux/chessy/  écrans
  ChessyApp.kt       module, pages du jeu, tableau de l'écran central
  Portail.kt         accueil en plein écran, expédition, coffre, foyer, remise à zéro
  PreparerCombat.kt  choix du rôle, de l'équipe et de l'adversaire
  EcranCombat.kt     scène, animations, commandes, bilan
  FicheHeros.kt      stats, inventaire du garage, boutique
  Talents.kt         arbre de talents
  Salon.kt           échanges d'équipement entre joueurs
dessins/heros_chessy.py                     dessin des huit héros, avec Blender
dessins/picazombie_chessy.py                Mme Picazombie, la galette et le coffre
```

## Données

| Type | Destinataire | Contenu |
| --- | --- | --- |
| `chessy` | tous | un héros par personne, écrit par l'écran central seulement |
| `chessy_echange` | tous | un échange du salon, écrit par l'écran central seulement |
| `chessy_ordre` | écran central | demande d'un joueur, ni gardée ni diffusée |

Un combat est entièrement décidé par la graine du héros et les gestes du joueur. Le téléphone n'envoie que ces gestes ; l'écran central rejoue le combat et calcule lui-même les gains. Hors ligne, les demandes attendent et le téléphone applique déjà les mêmes règles : il montre le bon héros sans attendre.

Il faut la version 10 de la liaison sur l'écran central. Avec un écran plus ancien, les demandes restent sur le téléphone.

## Règles

- 5 combats par jour rapportent : 3 défenses et 2 duels. Les combats manqués se gardent deux jours. Ensuite, on joue sans gain.
- Le niveau du foyer est la moyenne des héros actifs depuis 14 jours. Un héros trop faible est relevé à 80 % de cette puissance pendant une défense.
- Zombies par héros : 1 jusqu'au niveau 29, puis 2, 3 à partir de 60, 4 à partir de 90. Un Colosse vient toutes les 8 vagues.
- Un héros en retard sur le plus avancé gagne moitié plus d'expérience.
- Duel : puissance égalisée, une seule stat travaillée, moitié moins d'expérience en cas de défaite, rien en cas d'abandon.
- Garçon ou fille : choisi une seule fois, sans effet sur la force. Un héros créé avant ce choix le fait à sa prochaine visite.
- Talents : une branche par rôle, à peu près un point par niveau. Les points viennent des maîtrises seulement, jamais de l'équipement, pour qu'un objet prêté n'en donne pas. Un point placé ne se reprend pas. Un talent n'agit que dans son rôle.
- Changer de rôle en combat garde le tour et la part de PV, et rend une énergie. Il faut attendre le troisième tour pour changer encore. Les vagues font monter l'arme du rôle tenu à leur fin.
- Salon : l'objet proposé quitte le sac et attend dans l'échange. L'autre accepte ou refuse, puis celui qui a proposé récupère ce qui lui revient. Personne ne modifie le héros d'un autre : ses combats joués hors de la maison peuvent encore être en route. Une réponse arrivée trop tard est sans effet, mais compte comme une demande.
- Expédition : 12 heures hors de la maison, comptées par l'horloge de l'écran central. Rien d'autre n'est possible avant d'avoir ouvert le coffre : un objet au hasard et (3 à 6) × (10 + niveau) pièces. En janvier, au départ ou à l'ouverture, une galette des rois une fois sur deux.
- Galette : +10 % à toutes les stats pour les combats commencés dans les 10 minutes, jusqu'à la fin du combat. Une à la fois. Les galettes se gardent après janvier.
- Mme Picazombie : un essai par personne et par jour, sans réserve, à quatre. Réglée pour être battue deux fois sur trois environ. Victoire : objet rare ou mieux, 3 × (10 + niveau du foyer) pièces et l'expérience de trois vagues. Défaite : la moitié de l'expérience. Abandon : rien.
- Remise à zéro : réservée à un administrateur, ou à tous s'il n'y en a aucun. Les héros sont vidés et non supprimés, parce qu'une fiche supprimée ne revient jamais.
- Aucun achat en argent réel. Le jeu ne commande aucun appareil de la maison.

## Essais

`ChessyTest` (règles, équilibre, combats rejoués), `ChessyPartageTest` (vraie liaison chiffrée, retour après coupure), `EcransChessyTest` (écrans).

## Pas encore fait

- Défense et duel à plusieurs en direct : les alliés et l'adversaire sont les héros du foyer, joués par l'application.
- Colosse de la semaine, atelier, ensembles d'armure, effets uniques des objets légendaires, lien avec les tâches.
