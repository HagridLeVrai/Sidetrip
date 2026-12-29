<p align="right"><a href="README.md">English</a> | <b>Français</b></p>

<picture><img src="docs/sidetrip.fr.webp" width="100%" alt="Sidetrip installe et teste les apps que ton IA construit. Une version arrive, tu l’installes. Tu montres ce qui cloche. Claude demande, puis corrige. Tu as le dernier mot."></picture>

Claude te fait une app. Sidetrip l'amène sur ton téléphone, puis ramène tes retours à Claude : une capture entourée, deux mots dictés, et la version corrigée arrive au même endroit.

## Ce que fait l'app

<!-- The non-breaking spaces keep the columns wide enough on a phone, where they scroll sideways. -->
<table>
<tr>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/install-dark.fr.png">
<img src="docs/install-light.fr.png" width="100%" alt="La page d’une app, avec le bouton Mettre à jour et les nouveautés de la version">
</picture>
<h3>Installer&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
Tous tes APK au même endroit, avec les nouveautés de chaque version. Les mises à jour passent sans confirmation à partir d'Android 12, et tu peux revenir en arrière.
</td>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/report-dark.fr.png">
<img src="docs/report-light.fr.png" width="100%" alt="Une capture d’écran où le bug est entouré en rouge, avec le choix entre plantage, lenteur, bug et idée">
</picture>
<h3>Signaler&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
Partage une capture vers Sidetrip, entoure ce qui cloche, écris ou dicte. La version, le téléphone et le journal partent avec.
</td>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/follow-dark.fr.png">
<img src="docs/follow-light.fr.png" width="100%" alt="La discussion avec Claude : la correction, la nouvelle version à installer, et les boutons Toujours là et C’est corrigé">
</picture>
<h3>Suivre&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
Chaque retour est une discussion. Claude propose des réponses toutes faites, annonce la version corrigée, et c'est toi qui dis si c'est réglé.
</td>
</tr>
</table>

Clair ou sombre, avec la couleur que tu veux :

<img src="docs/themes.fr.png" width="100%" alt="L’écran d’accueil en bleu clair, vert clair, bleu sombre et orange sombre">

## Par où ça passe

<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/route-dark.fr.png">
<img src="docs/route-light.fr.png" width="100%" alt="Claude envoie les APK et ses questions dans apk-store, ton dépôt GitHub privé. Ton téléphone y prend les nouvelles versions et y dépose tes captures et tes réponses.">
</picture>

Tout tient dans un dépôt GitHub privé qui t'appartient. Il n'y a ni serveur, ni compte en plus.

## Démarrer

1. **Crée ton store** : un dépôt privé nommé [`apk-store`](https://github.com/new?name=apk-store&visibility=private).
2. **Installe Sidetrip** sur ton téléphone (Android 8 ou plus). Pour construire l'APK, vois [le code](#le-code).
3. **Relie les deux** : dans l'app, tape `ton-compte/apk-store` et touche **Créer le jeton**. Sur la page de GitHub, choisis *Only select repositories*, sélectionne `apk-store`, génère le jeton et colle-le dans l'app.

Le jeton n'ouvre que ce dépôt. Il est chiffré sur ton téléphone et n'est envoyé qu'à GitHub.

## Le skill pour Claude

Il apprend à Claude à publier dans ton store et à traiter tes retours.

**Dans Claude Code, sur ton ordinateur**

```bash
claude plugin marketplace add HagridLeVrai/Sidetrip
claude plugin install sidetrip@sidetrip
```

**Sur claude.ai** : ajoute le dossier [`plugin/skills/sidetrip`](plugin/skills/sidetrip) à tes skills. Il sert alors dans tes discussions et dans tes sessions Claude Code dans le cloud.

Donne à la session l'accès à `apk-store`, puis demande simplement :

> Mets-la sur Sidetrip.

> Traite mes retours.

### Pour aller plus loin

- **Corriger tout seul** : un retour lance une session Claude Code sans que tu ouvres quoi que ce soit. [Les étapes](plugin/skills/sidetrip/references/automatic-task.md)
- **Signaler depuis l'app testée** : trois doigts posés sur l'écran, et la capture part avec le journal. [Le module à ajouter](plugin/skills/sidetrip/references/probe.md)

## Le code

| Dossier | Contenu |
|---|---|
| [`app`](app) | l'app Android, en Kotlin et Compose |
| [`probe`](probe) | le module de test à mettre dans les apps, en Java et sans dépendance |
| [`demo`](demo) | une petite app qui s'en sert |
| [`plugin`](plugin) | le skill et ses scripts |
| [`tools`](tools) | un faux GitHub pour essayer l'app sans compte, et les images de cette page |

```bash
./gradlew :app:assembleDebug         # l'APK, dans app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest     # les tests, et chaque écran dessiné dans app/build/screens
```

<details>
<summary>Construire une version signée</summary>

Passe un fichier de propriétés (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) :

```bash
./gradlew :app:assembleRelease -Psigning=/chemin/vers/cle.properties
```

</details>

<details>
<summary>Essayer l'app sans GitHub, dans un émulateur</summary>

```bash
git init --bare /tmp/apk-store.git
python3 tools/fake_github.py /tmp/apk-store.git --port 8080
./gradlew :app:installDebug -PgitHubApi=http://10.0.2.2:8080/
```

Le dépôt s'appelle alors `tester/apk-store` et le jeton `test-token`.

</details>

<details>
<summary>Redessiner les images de cette page</summary>

Elles viennent des vrais écrans de l'app :

```bash
pip install playwright opencv-python-headless
README_FILM=/tmp/film SCREENS_LANGUAGE=fr ./gradlew :app:testDebugUnitTest --rerun
README_FILM=/tmp/film SCREENS_LANGUAGE=en ./gradlew :app:testDebugUnitTest --rerun
python3 tools/readme/build.py /tmp/film
```

Il faut aussi Chrome et ffmpeg.

</details>

## Licence

[MIT](LICENSE). La police Google Sans Flex est sous [licence OFL](licenses/GoogleSansFlex-OFL.txt), les icônes Material Symbols sous licence Apache 2.0.

Sidetrip n'est pas un produit d'Anthropic ni de GitHub.
