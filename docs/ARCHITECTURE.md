# MaDida — architecture hors ligne

## Parcours

1. L'utilisateur touche le microphone et prononce un nom.
2. `SimpleAudioRecorder` capture un fichier WAV PCM mono 16 kHz.
3. `LocalVoiceMatcher` extrait les MFCC, normalise les coefficients et compare l'enregistrement aux exemples de chaque contact avec DTW.
4. Chaque contact dispose d'une limite de rejet calculée à partir de la dispersion de ses propres exemples. Un son trop éloigné est rejeté.
5. Le contact reconnu est présenté à l'écran. L'utilisateur confirme avec **OUI** ou annule avec **NON**.
6. L'appel ne peut être lancé qu'après l'action explicite sur **OUI**.

Il n'y a plus de consignes vocales, de confirmation OUI/NON parlée, ni d'inscription d'exemples de sons à rejeter.

## Modules

- `MainActivity.kt` — interface Compose, enregistrement, affichage du contact reconnu, confirmation à l'écran et appel.
- `LocalData.kt` — stockage local, nettoyage des anciens audios, enregistrement WAV et lecture des exemples enregistrés.
- `LocalVoiceMatcher.kt` — extraction MFCC, DTW et seuil adaptatif par contact.
- `AndroidManifest.xml` — permissions microphone et téléphone uniquement.

## Limites

La limite par contact est une heuristique fondée sur les prononciations enregistrées ; elle ne garantit pas qu'un son inconnu sera toujours rejeté. Les seuils doivent être évalués avec la voix réelle, des noms phonétiquement proches, des répétitions et du bruit ambiant. Trois exemples par contact sont le minimum technique ; cinq à huit sont préférables.

La reconnaissance seule ne déclenche jamais un appel. L'application ne doit pas être considérée comme l'unique moyen de joindre les services d'urgence.
