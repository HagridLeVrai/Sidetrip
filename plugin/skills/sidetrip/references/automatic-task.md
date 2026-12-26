# La tâche automatique

Avec elle, un retour envoyé depuis le téléphone lance une session Claude Code qui le corrige et publie la version suivante. Sans elle, l'utilisateur demande simplement « traite mes retours Sidetrip » dans une session.

Quand « Corriger automatiquement » est coché dans l'app, Sidetrip assigne le retour à l'utilisateur. C'est cet événement qui lance la tâche, une seule fois par retour. Une réponse à une question, un « Toujours là » ou « Relancer Claude » l'assignent de nouveau.

## Ce que l'utilisateur fait, une fois

Toi, tu ne peux pas créer ce déclencheur à sa place.

1. Ouvrir [claude.ai/code/routines](https://claude.ai/code/routines) et créer une tâche.
2. Coller le texte ci-dessous, en remplaçant `COMPTE/apk-store`.
3. **Trigger** : *GitHub event*, dépôt `apk-store`, événement *Issue*, action *assigned*. Si la page le demande, installer l'app GitHub de Claude sur ce dépôt.
4. **Repository** : `apk-store` et le dépôt de chaque app à corriger.
5. **Cloud environment** : préparer de quoi construire un APK, voir plus bas.
6. Vérifier que le skill Sidetrip est disponible : ajouté à son compte Claude, ou présent dans `.claude/skills/sidetrip/` d'un des dépôts.

Chaque lancement compte dans l'usage de son abonnement.

### L'environnement

Par défaut, une session dans le cloud n'a pas le SDK Android et ne peut pas joindre le site de Google qui le fournit. Dans les réglages de l'environnement :

- **Allowed domains** : ajouter `dl.google.com`, en gardant *Allow package managers* coché.
- **Environment variables** : `ANDROID_HOME=/opt/android-sdk`
- **Setup script** : le contenu de `assets/setup-android.sh`. Il installe le SDK et accepte sa licence au nom de l'utilisateur : dis-le-lui.

Un jeu Godot a aussi besoin de Godot et de ses modèles d'export, à ajouter au même script.

## Le texte à coller

```text
Des retours de test viennent d'arriver sur Sidetrip. Traite-les avec le skill sidetrip.

Store : COMPTE/apk-store

1. Liste les retours qui t'attendent avec `reports.py … list --auto`. S'il n'y en a pas, arrête-toi là.
2. Pour chacun : lis-le, prends-le, corrige l'app dans son dépôt, vérifie que la correction marche, puis publie une nouvelle version avec publish.py et annonce-la avec `fixed`.
3. Pousse le code sur la branche principale du dépôt de l'app, et la version sur la branche main du store : je teste directement depuis mon téléphone.
4. S'il te manque une information, pose une question avec `ask` et passe au retour suivant. N'attends pas la réponse.
5. Si tu ne peux pas corriger, rends le retour avec `drop` en disant pourquoi.

Reste sur ce que le retour demande. Pas de refonte ni de fonctionnalité en plus.
```

Si l'utilisateur préfère relire le code avant, remplacer la première moitié du point 3 par « Ouvre une pull request dans le dépôt de l'app » : la version est quand même publiée sur Sidetrip pour qu'il la teste.
