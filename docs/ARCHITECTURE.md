# MaDida — architecture hors ligne

## Parcours

1. L'utilisateur touche le microphone et prononce un nom.
2. `SimpleAudioRecorder` capture un fichier WAV PCM mono 16 kHz avec la source Android `VOICE_RECOGNITION` (retour à `MIC` si cette source ne démarre pas).
3. Si le téléphone implémente `NoiseSuppressor`, MaDida l'attache à la session AudioRecord pour tenter d'atténuer les conversations concurrentes et autres bruits. Sinon, l'enregistrement continue sans cet effet.
4. `LocalVoiceMatcher` extrait les MFCC, normalise les coefficients et compare l'enregistrement aux exemples de chaque contact avec DTW.
5. Le contact ayant la distance la plus faible reste le candidat choisi. Il est accepté si sa distance passe le seuil individuel de ce contact. Aucun écart minimal supplémentaire avec le deuxième candidat n'est imposé.
6. Si aucun contact ne passe son seuil, l'écran revient au microphone avec une icône de réessai, sans texte supplémentaire.
7. Le contact reconnu est présenté à l'écran. L'utilisateur confirme avec **OUI** ou annule avec **NON**.
8. L'appel ne peut être lancé qu'après l'action explicite sur **OUI**.

Il n'y a plus de consignes vocales, de confirmation OUI/NON parlée, ni d'inscription d'exemples de sons à rejeter.

## Modules

- `MainActivity.kt` — interface Compose, enregistrement, affichage du contact reconnu, confirmation à l'écran et appel.
- `LocalData.kt` — stockage local, nettoyage des anciens audios, enregistrement WAV et lecture des exemples enregistrés.
- `LocalVoiceMatcher.kt` — extraction MFCC, DTW et seuil adaptatif par contact.
- `AndroidManifest.xml` — permissions microphone et téléphone uniquement.

## Limites

La limite par contact est une heuristique fondée sur les prononciations enregistrées ; elle ne garantit pas qu'un son inconnu sera toujours rejeté. Le réducteur de bruit dépend du téléphone et ne permet pas d'identifier séparément les personnes qui parlent : il tente seulement d'atténuer les conversations concurrentes. Une voix superposée peut encore être mal reconnue, et une validation en environnement réel est indispensable. Trois exemples par contact sont le minimum technique ; cinq à huit sont préférables.

La reconnaissance seule ne déclenche jamais un appel. L'application ne doit pas être considérée comme l'unique moyen de joindre les services d'urgence.

## Test de la capture vocale

Comparer le comportement sur le même téléphone, à courte distance du microphone : pièce calme, télévision en arrière-plan, une personne qui parle à côté, puis plusieurs voix simultanées. Vérifier que les correspondances valides restent acceptées, que les sons trop éloignés sont rejetés et que le rejet affiche uniquement l'icône de réessai.
