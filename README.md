# Maison

Application Android de la maison : un écran central et des téléphones qui partagent les mêmes informations sur le Wi-Fi.

- `socle` : données, synchronisation chiffrée et règles, en Kotlin sans Android, avec ses tests.
- `app` : écrans (Jetpack Compose) et modules.

Au premier lancement, l'appareil devient « Écran central » ou « Téléphone ». L'écran central garde les données ; chaque téléphone s'y relie avec un code à usage unique et garde ses changements en attente quand il est hors ligne.

## Accès à distance

Hors du Wi-Fi, la liaison passe par un réseau privé Tailscale intégré à l'application, sans VPN Android ni port ouvert sur la box. L'écran central y reste relié et partage son adresse privée ; un téléphone ne l'ouvre que s'il ne trouve pas l'écran central sur le Wi-Fi.

Cette partie est écrite en Go, dans `distance` :

```
distance/construire.sh essai   # liaison complète avec un faux serveur Tailscale
distance/construire.sh         # fabrique app/libs/tunnel.aar, nécessaire à l'application
```

## Appels et musique

La voix et l'image passent en WebRTC directement entre les appareils ; l'écran central ne fait que passer les signaux (`socle/.../regles/Appels.kt`). Un téléphone hors de la maison utilise le relais TURN de l'écran central (`distance/tunnel/relais.go`), joignable seulement par le réseau privé ou le Wi-Fi.

La musique est celle du lecteur ouvert sur l'écran central, commandé par sa session Android (`Platine.kt`).

## Appareils de la maison

L'écran central est le seul à parler aux appareils et aux services (`socle/.../services`) ; les téléphones lui envoient leurs demandes. Les robots iRobot sont commandés par le Wi-Fi local, la tondeuse Stiga et la borne Ohme par le service de leur application. Aucune de ces liaisons n'est officielle. Leur fonctionnement a été compris grâce aux projets roombapy, roombapy-prime, stiga-api et stiga_lawn_mower_hacs.

## Alarme

L'écran central décide de tout (`ArbitreAlarme` dans `socle/.../regles/Alarme.kt`) : un indice prévient les téléphones, deux indices différents font sonner la sirène. `Garde.kt` ouvre caméra, micro et capteur de position seulement pendant que l'alarme est active ; les images sont analysées sur l'appareil et ne sont enregistrées qu'après un indice. Le bruit de verre brisé est reconnu par le modèle YAMNet de Google (`app/src/main/assets/yamnet.tflite`, licence Apache 2.0).

## Historique des connexions au Wi-Fi

L'écran central note quand chaque téléphone relié arrive sur le Wi-Fi de la maison et le quitte (`CarnetPassages` dans `socle/.../regles/Passages.kt`), et le garde 90 jours. Cet historique n'est pas partagé avec les autres données : un téléphone le demande, et l'écran central ne le remet qu'à un administrateur.

## Miroir

Le reflet va droit de la caméra à l'écran de l'appareil (`Miroir.kt`) : rien n'est gardé ni envoyé. Appels, alarme et miroir se partagent la caméra : un appel passe avant le miroir, et le miroir avant la caméra vue en direct.

## Sauvegarde des anniversaires

Un administrateur choisit une fois un fichier de Google Drive dans le sélecteur d'Android ; l'appareil y copie ensuite les anniversaires chaque mois et garde les 12 dernières copies (`SauvegardeDrive.kt`). L'application Drive se charge de l'envoi : aucun compte développeur Google n'est nécessaire.

## Mises à jour de l'application

Un administrateur choisit un fichier d'installation dans Réglages, Mises à jour, et le propose à toute la maison (`MisesAJour` dans `socle/.../regles/MisesAJour.kt`). L'écran central le reçoit par la liaison chiffrée, en vérifie le nom, la signature et la version (`MisesAJourApp.kt`), puis s'installe en premier : la version n'est proposée aux téléphones qu'ensuite. Le fichier voyage par morceaux réclamés un à un, et la réception reprend après une coupure (`Paquets.kt`). Rien ne passe par Internet.

## Jeux

Les échecs partagent la liste des coups. La bataille navale cache les flottes : l'écran central arbitre seul la partie et ne donne à chaque téléphone que ce qu'il a le droit de voir. Guerre de Territoires et Qui a posé la Bombe ? suivent le même principe, sur un socle commun. La page « Jeux » montre les parties en cours et le tableau des scores de la semaine. Dans Chessy Zombies, chacun fait grandir un héros sur son téléphone et l'écran central rejoue ses combats pour en valider les gains. Voir [jeux.md](jeux.md), [bataille-navale.md](bataille-navale.md) et [chessy-zombies.md](chessy-zombies.md).

## Accueil de l'écran central

Il n'annonce que ce qui est inscrit dans `AccueilCentral.kt` : alarme déclenchée, robot ou tondeuse en difficulté, minuteurs, anniversaires du jour, menu, arrivées et tâches du jour de chacun. Les autres modules n'y ont que leur icône ; les téléphones gardent toutes leurs tuiles.

Un jour neutralisé (férié, télétravail, congés) n'a pas d'heure d'arrivée (`Arrivees.motif` dans `socle/.../regles/Arrivees.kt`). Les jours fériés sont calculés sur l'appareil (`Feries.kt`).

## Ajouter un module

1. Déclarer un `Module` (identifiant, nom, onglet, types de données, rôles).
2. Écrire son `ModuleApp` dans `app/src/main/kotlin/maison/app/modules`.
3. L'ajouter à la liste `MODULES` et à une rubrique de `RUBRIQUES`, le sous-menu de sa section (`ModuleApp.kt`).
4. L'ajouter à un cadre de `CADRES` (`Cadres.kt`) pour avoir une icône d'accès sur l'accueil.

## Compiler

```
gradle :socle:test :app:testDebugUnitTest
gradle :app:assembleRelease
```

Les variables `OHME_CLE` et `STIGA_CLE` activent ces deux services ; elles ne sont pas dans ce dépôt. Il faut Gradle 8.14, un JDK 17 ou plus récent et le SDK Android 36. La version signée demande `maison.jks` et la variable `MAISON_CLE`, qui ne sont pas dans ce dépôt.

## Serrure

`Welock.kt` ouvre une serrure WELOCK par le Bluetooth de l'écran central (`BluetoothAndroid.kt`). La serrure donne un nombre, le compte WELOCK en tire l'ordre d'ouverture. Méthode non officielle, décrite par le projet libre [welock-bluetooth](https://github.com/Ebenhoeh80/welock-bluetooth) (licence MIT). Une ouverture passe toujours par `ArbitreSerrure` : téléphone habilité, demande de moins de 30 secondes, jamais deux fois. Aucune réponse de forme inconnue n'est interprétée.
