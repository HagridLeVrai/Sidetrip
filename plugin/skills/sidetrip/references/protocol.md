# Le format du store

À suivre à la main seulement quand `publish.py` ou `reports.py` ne peut pas tourner.

## Les versions

```text
apps/<applicationId>/app.json
apps/<applicationId>/icon.png        carré, 192 px ou plus
apps/<applicationId>/<versionCode>.apk
signing/test.properties, test.jks    la clé de test commune
```

```json
{
  "schema": 1,
  "id": "com.exemple.rebond",
  "name": "Rebond",
  "source": "compte/rebond",
  "releases": [
    {
      "versionCode": 7,
      "versionName": "0.7.0",
      "publishedAt": "2026-12-26T18:30:00Z",
      "apk": "7.apk",
      "size": 24117248,
      "sha256": "…",
      "certSha256": "…",
      "minSdk": 26,
      "summary": "collision corrigée",
      "changes": ["La balle ne traverse plus la raquette"],
      "checks": ["Finir deux niveaux sans perdre de balle"],
      "fixes": [12],
      "commit": "a41f9c2"
    }
  ]
}
```

`sha256` est celle du fichier, `certSha256` celle du certificat de signature. La version la plus récente vient en premier. Une version sans APK reste dans l'historique mais ne s'installe plus. L'APK et `app.json` partent dans le même commit, sur `main`.

Un APK de plus de 100 Mo ne va pas dans git. Il est le seul fichier d'une release GitHub du store, marquée « prerelease », dont le tag est `<applicationId>-<versionCode>-<7 premiers caractères de sha256>`. La version porte alors `"asset"`, l'identifiant de ce fichier chez GitHub, et `size` doit être exact. Envoie-le avant de pousser `app.json`.

## Les retours

Un retour est une issue. Tout ce qui est écrit par l'app ou par toi finit par un marqueur caché, car vous utilisez le même compte GitHub :

```text
Corrigé : la balle ne traverse plus la raquette.

<!-- sidetrip {"from":"claude","release":7} -->
```

| Champ | Sens |
|---|---|
| `from` | `tester` ou `claude`. Sans lui, l'app affiche le message comme celui d'une autre personne. |
| `choices` | jusqu'à trois réponses toutes faites, avec une question |
| `release` | `versionCode` qui contient la correction |
| `app`, `versionCode`, `versionName`, `kind` | ce que l'app met dans un retour |
| `captures` | chemins des images, sur la branche `feedback` du store |

Dans ce JSON, écris `\u003e` pour `>` et `-\u002d` pour deux tirets de suite.

Un label au plus dit où en est le retour :

| Label | L'app affiche |
|---|---|
| aucun | envoyé, à traiter |
| `in-progress` | en cours. Sans nouvelle depuis deux heures, une autre session peut le reprendre. |
| `question` | Claude attend une réponse, avec les `choices` du dernier message |
| `to-validate` | à valider, avec la version `release` à installer |

Une issue fermée est un retour terminé : c'est l'utilisateur qui ferme. Une issue assignée est confiée à la tâche automatique ; ne change pas l'assignation, l'app s'en sert pour relancer la tâche.
