# Chessy Zombies

Un RPG au tour par tour, sans fin. Chaque personne du foyer a un héros, à rendre toujours plus fort. Des zombies attaquent la maison par vagues ; plus le foyer progresse, plus ils sont forts et nombreux.

On joue sur son téléphone, même hors de la maison. L'écran central montre les héros et le niveau du foyer, et valide les gains.

## Fichiers

```
socle/src/main/kotlin/maison/jeux/chessy/   règles, sans écran ni réseau
  Combat.kt          rôles, zombies, compétences, tour par tour
  Heros.kt           maîtrises, équipement, boutique, nouveau jour
  Affrontements.kt   défense par vagues, duel, combat rejoué
  Chessy.kt          données partagées, demandes, ArbitreChessy
app/src/main/kotlin/maison/app/jeux/chessy/  écrans
  ChessyApp.kt       module, accueil du jeu, tableau de l'écran central
  PreparerCombat.kt  choix du rôle, de l'équipe et de l'adversaire
  EcranCombat.kt     scène, animations, commandes, bilan
  FicheHeros.kt      stats, équipement, sac, boutique
```

## Données

| Type | Destinataire | Contenu |
| --- | --- | --- |
| `chessy` | tous | un héros par personne, écrit par l'écran central seulement |
| `chessy_ordre` | écran central | demande d'un joueur, ni gardée ni diffusée |

Un combat est entièrement décidé par la graine du héros et les gestes du joueur. Le téléphone n'envoie que ces gestes ; l'écran central rejoue le combat et calcule lui-même les gains. Hors ligne, les demandes attendent et le téléphone applique déjà les mêmes règles : il montre le bon héros sans attendre.

Il faut la version 8 de la liaison sur l'écran central. Avec un écran plus ancien, les demandes restent sur le téléphone.

## Règles

- 5 combats par jour rapportent : 3 défenses et 2 duels. Les combats manqués se gardent deux jours. Ensuite, on joue sans gain.
- Le niveau du foyer est la moyenne des héros actifs depuis 14 jours. Un héros trop faible est relevé à 80 % de cette puissance pendant une défense.
- Zombies par héros : 1 jusqu'au niveau 29, puis 2, 3 à partir de 60, 4 à partir de 90. Un Colosse vient toutes les 8 vagues.
- Un héros en retard sur le plus avancé gagne moitié plus d'expérience.
- Duel : puissance égalisée, une seule stat travaillée, moitié moins d'expérience en cas de défaite, rien en cas d'abandon.
- Aucun achat en argent réel. Le jeu ne commande aucun appareil de la maison.

## Essais

`ChessyTest` (règles, équilibre, combats rejoués), `ChessyPartageTest` (vraie liaison chiffrée, retour après coupure), `EcransChessyTest` (écrans).

## Pas encore fait

- Défense et duel à plusieurs en direct : les alliés et l'adversaire sont les héros du foyer, joués par l'application.
- Colosse de la semaine, atelier, ensembles d'armure, effets uniques des objets légendaires, lien avec les tâches.
