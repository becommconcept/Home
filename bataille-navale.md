# Bataille navale « Mer commune »

De 2 à 6 joueurs sur une même grille. L'écran central affiche le plateau, chaque joueur place sa flotte et tire depuis son téléphone.

## Fichiers

```
socle/src/main/kotlin/maison/
  regles/Naval.kt            moteur pur : règles, états, placement, tir, fin, recommencer
  regles/NavalPartage.kt     demandes des joueurs, lecture des parties, ArbitreNaval (autorité et masquage)
  jeux/commun/               socle partagé avec les autres jeux, voir jeux.md
  socle/Central.kt           interface Arbitre : demandes traitées une à la fois, types protégés
app/src/main/kotlin/maison/app/modules/
  NavalApp.kt                module, salon et réglages (liste des parties : jeux/commun/JeuApp.kt)
  NavalCentral.kt            plateau de l'écran central (HostScreen), en hauteur ou en largeur
  NavalTelephone.kt          placement et tir sur un téléphone (PlayerScreen)
  NavalDessin.kt             grille, couleurs, animations, ProfilJoueur
  NavalSons.kt               sons propres à ce jeu
```

Tests : `NavalTest` (règles), `NavalPartageTest` (vraie liaison chiffrée entre un écran central et trois téléphones), `EcransNavalTest`, `AvisTest`.

## Données

| Demandé | Dans le code | Contenu |
| --- | --- | --- |
| `GameRoom` | `PartieNavale` | `id` (gameId), `code`, `createur`, `config`, `phase`, `version`, joueurs, récifs, navires, tirs, ordre, tour, manche |
| `matchVersion` | `PartieNavale.version` | augmente à chaque recommencement |
| `CellState.occupants` | `PartieNavale.occupants(case)` | déduit des navires, du plus ancien au plus récent, `couches` au plus |
| `Ship` | `Navire` | joueur, cases, cases touchées, instant du placement |
| `PlayerProfile` | `ProfilJoueur` | identifiant, prénom et couleur du profil de la maison ; la photo vient de `Visage` |
| `STACK_SHOCKWAVE`, `STACK_FIFO` | `Superposition.ONDE_DE_CHOC`, `ANCIENNETE` | la première par défaut |
| `LOBBY`, `PLACEMENT`, `PLAYING`, `GAME_OVER` | `PhaseNavale.SALON`, `PLACEMENT`, `COMBAT`, `FINIE` | |

Une case est un nombre : `ligne * taille + colonne`.

Quatre types de données partagées, tous indexés par l'identifiant de la partie :

- `naval` : partie masquée, pour tous. Aucun navire à flot n'y figure avant la fin.
- `naval_flotte` : flotte d'un joueur, remise à lui seul.
- `naval_secret` : partie complète, sans destinataire. Elle ne quitte pas l'écran central.
- `naval_ordre` : demande d'un joueur. L'écran central la traite sans la garder ni la diffuser.

## Demandes

L'écran central connaît l'auteur par la liaison : une demande ne dit pas qui la fait.

| Demande | Permise à | Ignorée ou refusée si |
| --- | --- | --- |
| `Creer`, `Rejoindre` | tout téléphone ; `Creer` aussi à l'écran central | partie commencée ou complète |
| `Regler`, `Lancer` | créateur, écran central ; `Lancer` aussi à tout inscrit si la partie a été ouverte sur l'écran central | hors du salon, moins de deux joueurs |
| `Placer(version, flotte)` | joueur | navire impossible, ou « Zone saturée » : toute la flotte est refusée d'un bloc |
| `Tirer(version, coup, case)` | joueur actif | version ou coup passé, case déjà visée |
| `Passer(version, coup)` | créateur, écran central | tour déjà passé |
| `Signaler` | joueur éliminé | déjà envoyé dans cette manche |
| `Quitter` | soi-même ; créateur et écran central pour un autre | en combat, la flotte est coulée |
| `Recommencer(version)` | créateur, écran central ; tout joueur une fois la partie finie | version passée |
| `Supprimer` | créateur, écran central ; tout joueur une fois la partie lancée | |
| `Echeance` | écran central | l'heure de fin n'est pas atteinte |

`version` et `coup` rendent chaque demande sans effet la seconde fois : un téléphone peut la renvoyer après une coupure.

## Choix de règles

- **Score** : 1 point par navire touché, 3 par navire coulé, 8 de moins pour avoir coulé le sien. Toucher son propre navire rapporte 1 point comme un autre, sinon le score le trahirait.
- **Dernier à flot** : si les derniers navires coulent du même tir, la partie est nulle.
- **Par ancienneté** : une case touchée peut être visée de nouveau, jusqu'au nombre de couches permis, sinon le navire du dessous serait hors d'atteinte.
- **Refus** : le joueur sait quel navire déplacer, jamais quelle case ni qui l'occupe.

## Branchement dans l'application

- Écran central : `Central(dossier, arbitres = listOf(ArbitreNaval()))`, dans `Maison.kt`.
- Écrans : `NavalApp` dans la liste `MODULES` (`ModuleApp.kt`), onglet `JEUX`.
- Profils : `joueursNavals()` traduit les profils de la maison en `ProfilJoueur`.
- L'écran central doit avoir la version 5 de la liaison. Avec un écran central plus ancien, le téléphone garde ses demandes et le dit.
