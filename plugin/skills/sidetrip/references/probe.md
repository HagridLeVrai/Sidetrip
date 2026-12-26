# Le module de test

Une fois dans une app, il ouvre Sidetrip :

- **quand trois doigts restent posés sur l'écran**, avec la capture et le journal ;
- **quand l'app plante**, avec l'erreur et le journal.

Rien ne part tout seul : Sidetrip affiche ce qu'il a reçu et attend que l'utilisateur envoie. Le module pèse 16 Ko, n'a aucune dépendance et démarre sans une ligne de code. Il demande Android 6 ou plus.

Il est réservé aux versions de test. Ne le laisse pas dans une version destinée au Play Store.

## Projet Android

Copie `assets/sidetrip-probe.aar` (à côté de ce skill) dans `app/libs/`, puis :

```kotlin
dependencies {
    debugImplementation(files("libs/sidetrip-probe.aar"))
}
```

Utilise `implementation` si ce sont des versions release que tu publies sur Sidetrip.

Une app web dans une WebView n'a rien de plus à faire : la capture contient la page.

## Projet Godot

Il faut l'option **Use Gradle Build** dans l'export Android. Copie alors l'AAR dans `android/build/libs/debug/` et `android/build/libs/release/`. Le jeu est dessiné sur sa propre surface, que le module sait capturer. Cette intégration n'a pas encore été essayée sur un vrai jeu : vérifie-la la première fois.

## Ce que l'app peut ajouter

```java
import io.github.hagridlevrai.sidetrip.probe.Probe;

Probe.put("Niveau", 3);          // une ligne de plus dans chaque retour
Probe.log("vague 12 lancée");    // gardé pour le prochain retour
Probe.report();                  // ouvre Sidetrip, depuis un bouton par exemple
```

`put` est ce qui aide le plus à reproduire un problème : le niveau, la graine du hasard, les images par seconde, l'état de la partie. Mets à jour ces valeurs quand elles changent.

Certains téléphones réservent le geste à trois doigts à leur propre capture d'écran. Prévois alors un bouton qui appelle `Probe.report()`.
