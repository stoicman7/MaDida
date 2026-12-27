# MaDida

Application Android hors ligne pour appeler les contacts enregistrés à partir de leur nom prononcé.

## Utilisation

1. Touchez le grand microphone.
2. Prononcez le nom du contact.
3. Vérifiez le nom affiché.
4. Touchez **OUI** pour appeler ou **NON** pour recommencer.

Aucun appel n'est lancé par la reconnaissance seule. La confirmation se fait à l'écran. L'application ne diffuse plus de consigne vocale ni de confirmation audio.

## Configuration des contacts

Dans Réglages, ajoutez le nom et le numéro de chaque contact. Pour chaque personne, enregistrez au moins trois prononciations avec le microphone. Cinq à huit exemples variés sont recommandés.

Les prononciations sont enregistrées localement en WAV mono 16 kHz. Les extraits peuvent être écoutés ou supprimés individuellement. Un bouton permet de tester la reconnaissance sans passer d'appel.

## Reconnaissance vocale

MaDida utilise des caractéristiques acoustiques MFCC et un alignement temporel DTW. Elle compare la voix à un petit ensemble fermé de prononciations enregistrées. Elle ne transcrit pas les paroles et ne dépend pas de l'orthographe ni d'une connexion Internet.

Le rejet d'un son inconnu repose désormais sur la variabilité des exemples enregistrés pour chaque contact. C'est une heuristique, pas une garantie. La précision doit être vérifiée avec la voix réelle, des noms proches, différents niveaux de bruit et des essais de noms inconnus. Ne considérez pas cette version comme l'unique moyen de joindre les services d'urgence.

## Confidentialité et appels

- Les enregistrements et les contacts restent dans le stockage privé de l'application.
- Aucun audio n'est envoyé sur Internet.
- Aucune permission Internet n'est déclarée.
- L'appel n'est lancé qu'après confirmation visuelle **OUI**.
- Si l'autorisation d'appel direct est refusée, Android ouvre le composeur téléphonique.

## Construire l'APK

Le dépôt construit l'application avec GitHub Actions. Ouvrez **Actions**, sélectionnez le dernier workflow **Android CI**, puis téléchargez l'artefact **MaDida-APK**. Le fichier à l'intérieur s'appelle **MaDida.apk**.

Pour construire localement avec Gradle :

```bash
gradle --no-daemon clean :app:copyDebugApk
```

Le fichier final est créé ici :

```text
app/build/outputs/apk/madida/MaDida.apk
```

Le projet utilise Java 17, Android SDK 35 et Gradle 8.10.2.
