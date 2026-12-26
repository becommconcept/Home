# Maison

Application Android de la maison : un écran central et des téléphones qui partagent les mêmes informations sur le Wi-Fi.

- `socle` : données, synchronisation chiffrée et règles, en Kotlin sans Android, avec ses tests.
- `app` : écrans (Jetpack Compose) et modules.

Au premier lancement, l'appareil devient « Écran central » ou « Téléphone ». L'écran central garde les données ; chaque téléphone s'y relie avec un code à usage unique et garde ses changements en attente quand il est hors ligne.

## Ajouter un module

1. Déclarer un `Module` (identifiant, nom, onglet, types de données, rôles).
2. Écrire son `ModuleApp` dans `app/src/main/kotlin/maison/app/modules`.
3. L'ajouter à la liste `MODULES`.

## Compiler

```
gradle :socle:test :app:testDebugUnitTest
gradle :app:assembleRelease
```

Il faut Gradle 8.14, un JDK 17 ou plus récent et le SDK Android 36. La version signée demande `maison.jks` et la variable `MAISON_CLE`, qui ne sont pas dans ce dépôt.
