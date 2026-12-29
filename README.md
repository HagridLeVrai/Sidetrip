<p align="right"><b>English</b> | <a href="README.fr.md">Français</a></p>

<picture><img src="docs/sidetrip.en.webp" width="100%" alt="Sidetrip installs and tests the apps your AI builds. A new version lands, you install it. You show what’s wrong. Claude asks, then fixes it. You get the final say."></picture>

Claude builds you an app. Sidetrip brings it to your phone, then takes your feedback back to Claude: circle the problem on a screenshot, dictate a few words, and the fixed version shows up in the same place.

> [!NOTE]
> The app follows your phone's language, in English or French. The skill is written in French for now.

## What the app does

<!-- The non-breaking spaces keep the columns wide enough on a phone, where they scroll sideways. -->
<table>
<tr>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/install-dark.en.png">
<img src="docs/install-light.en.png" width="100%" alt="An app’s page, with the update button and what’s new in this version">
</picture>
<h3>Install&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
All your APKs in one place, with what's new in each version. From Android 12 on, updates install without asking, and you can go back to an older version.
</td>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/report-dark.en.png">
<img src="docs/report-light.en.png" width="100%" alt="A screenshot with the bug circled in red, and a choice between crash, slowness, bug and idea">
</picture>
<h3>Report&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
Share a screenshot to Sidetrip, circle what's wrong, type or dictate. The version, the phone model and the log go with it.
</td>
<td width="33%" valign="top">
<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/follow-dark.en.png">
<img src="docs/follow-light.en.png" width="100%" alt="The conversation with Claude: the fix, the new version to install, and the buttons “Still there” and “It’s fixed”">
</picture>
<h3>Follow up&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;</h3>
Each report is a conversation. Claude suggests ready-made answers and tells you when a fix is out, and you decide whether it's solved.
</td>
</tr>
</table>

Light or dark, in the color you want:

<img src="docs/themes.en.png" width="100%" alt="The home screen in light blue, light green, dark blue and dark orange">

## How it travels

<picture>
<source media="(prefers-color-scheme: dark)" srcset="docs/route-dark.en.png">
<img src="docs/route-light.en.png" width="100%" alt="Claude sends APKs and questions to apk-store, your private GitHub repo. Your phone gets new versions from it, and sends your screenshots and replies to it.">
</picture>

Everything lives in a private GitHub repo that you own. There is no server and no extra account.

## Get started

1. **Create your store**: a private repo named [`apk-store`](https://github.com/new?name=apk-store&visibility=private).
2. **Install Sidetrip** on your phone (Android 8 or later). To build the APK, see [the code](#the-code).
3. **Connect the two**: in the app, type `your-account/apk-store` and tap **Create the token**. On GitHub's page, choose *Only select repositories*, pick `apk-store`, generate the token and paste it into the app.

The token only opens that repo. It is encrypted on your phone and sent to GitHub only.

## The skill for Claude

It teaches Claude to publish to your store and to handle your feedback.

**In Claude Code, on your computer**

```bash
claude plugin marketplace add HagridLeVrai/Sidetrip
claude plugin install sidetrip@sidetrip
```

**On claude.ai**: add the [`plugin/skills/sidetrip`](plugin/skills/sidetrip) folder to your skills. It then works in your chats and in your Claude Code sessions in the cloud.

Give the session access to `apk-store`, then just ask:

> Put it on Sidetrip.

> Handle my Sidetrip feedback.

### Going further

- **Automatic fixes**: a report starts a Claude Code session without you opening anything. [The steps, in French](plugin/skills/sidetrip/references/automatic-task.md)
- **Report from the app you're testing**: hold three fingers on the screen, and the screenshot leaves with the log. [The module to add, in French](plugin/skills/sidetrip/references/probe.md)

## The code

| Folder | Contents |
|---|---|
| [`app`](app) | the Android app, in Kotlin and Compose |
| [`probe`](probe) | the test module to put in your apps, in Java with no dependencies |
| [`demo`](demo) | a small app that uses it |
| [`plugin`](plugin) | the skill and its scripts |
| [`tools`](tools) | a fake GitHub to try the app without an account, and the pictures on this page |

```bash
./gradlew :app:assembleDebug         # the APK, in app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest     # the tests, and every screen drawn in app/build/screens
```

<details>
<summary>Build a signed version</summary>

Pass a properties file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`):

```bash
./gradlew :app:assembleRelease -Psigning=/path/to/key.properties
```

</details>

<details>
<summary>Try the app without GitHub, in an emulator</summary>

```bash
git init --bare /tmp/apk-store.git
python3 tools/fake_github.py /tmp/apk-store.git --port 8080
./gradlew :app:installDebug -PgitHubApi=http://10.0.2.2:8080/
```

The repo is then `tester/apk-store` and the token `test-token`.

</details>

<details>
<summary>Redraw the pictures on this page</summary>

They come from the app's real screens:

```bash
pip install playwright opencv-python-headless
README_FILM=/tmp/film SCREENS_LANGUAGE=fr ./gradlew :app:testDebugUnitTest --rerun
README_FILM=/tmp/film SCREENS_LANGUAGE=en ./gradlew :app:testDebugUnitTest --rerun
python3 tools/readme/build.py /tmp/film
```

You also need Chrome and ffmpeg.

</details>

## License

[MIT](LICENSE). The Google Sans Flex font is under the [OFL](licenses/GoogleSansFlex-OFL.txt), and the Material Symbols icons are under Apache 2.0.

Sidetrip is not a product of Anthropic or GitHub.
