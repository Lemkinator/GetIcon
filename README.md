<div align="center">

<img src="img/GetIcon_squircle.png" width="120" alt="">

# Get Icon

See, style and save the icon of any app, in One UI style.

<a href="https://play.google.com/store/apps/details?id=de.lemke.geticon"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="80" alt="Get it on Google Play"></a>

[Download the APK](https://github.com/Lemkinator/GetIcon/releases/latest/download/app-release.apk) · [Website](https://www.leonard-lemke.com/apps/geticon) · [Privacy policy](https://www.leonard-lemke.com/apps/geticon/privacy-policy)

[![Release](https://img.shields.io/github/v/release/Lemkinator/GetIcon?label=release)](https://github.com/Lemkinator/GetIcon/releases) [![CI](https://img.shields.io/github/actions/workflow/status/Lemkinator/GetIcon/ci.yml?branch=main&label=CI)](https://github.com/Lemkinator/GetIcon/actions/workflows/ci.yml) [![Coverage](https://img.shields.io/codecov/c/github/Lemkinator/GetIcon?label=coverage)](https://codecov.io/gh/Lemkinator/GetIcon) [![CodeFactor](https://www.codefactor.io/repository/github/lemkinator/geticon/badge)](https://www.codefactor.io/repository/github/lemkinator/geticon)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="app/src/test/screenshots/main_default_dark.png">
  <img src="app/src/test/screenshots/main_default.png" width="150" alt="Your apps">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="app/src/test/screenshots/icon_default_dark.png">
  <img src="app/src/test/screenshots/icon_default.png" width="150" alt="Icon of an app">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="app/src/test/screenshots/icon_shape_square_dark.png">
  <img src="app/src/test/screenshots/icon_shape_square.png" width="150" alt="Icon as a square">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="app/src/test/screenshots/icon_color_enabled_dark.png">
  <img src="app/src/test/screenshots/icon_color_enabled.png" width="150" alt="Icon in your colors">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="app/src/test/screenshots/settings_default_dark.png">
  <img src="app/src/test/screenshots/settings_default.png" width="150" alt="Settings">
</picture>

</div>

## What it does

- **Pick** an app from your phone, or open an APK file.
- **Choose** among all icons of an app: the original, the one of your home screen and those you can switch to in the app.
- **Style** it: shape, size and your own colors.
- **Save, copy or share** the icon as a picture.
- **Take many at once**: select several apps and save their icons in one ZIP file.

English and German, for phone and tablet.

To list your apps, the app uses the Android permission to see all installed apps. The icons are made on the phone.

## Report a problem

[Bug](https://github.com/Lemkinator/GetIcon/issues/new?template=bug_report.yml) · [Idea](https://github.com/Lemkinator/GetIcon/issues/new?template=feature_request.yml) · [Question](https://github.com/Lemkinator/GetIcon/discussions/new?category=q-a)

## Under the hood

| Part | Made with |
| --- | --- |
| Screens | Kotlin and Android Views with the [One UI design library](https://github.com/tribalfs/oneui-design), shared screens from [common-utils](https://github.com/Lemkinator/common-utils) |
| Structure | `ui`, `domain` and `data` layers, ViewModels with StateFlow, Hilt |
| Icons | Own drawing of the layers, shapes and colors, without an image library |
| Tests | Kotest, Robolectric, screenshot tests with Roborazzi, architecture rules with Konsist |

<details>
<summary><b>Build it yourself</b></summary>
<br>

1. Install [Android Studio](https://developer.android.com/studio), which brings the Android SDK and a JDK. For builds in a terminal, set `ANDROID_HOME` to the SDK and `JAVA_HOME` to the JDK.
2. Create a GitHub [token](https://github.com/settings/tokens/new) with the scope `read:packages`, because the One UI design library and common-utils are on GitHub Packages.
3. Set your username and the token as `GH_USERNAME` and `GH_ACCESS_TOKEN` in the environment, or as `ghUsername` and `ghAccessToken` in `~/.gradle/gradle.properties`.
4. Connect a phone and run `./gradlew installDebug`. The debug app stands beside the released one.

The rules of the code are in [CLAUDE.md](CLAUDE.md).

</details>

## Stats

[![API level](https://badgen.net/badge/API/26%2B/green)](https://developer.android.com/tools/releases/platforms) [![Kotlin](https://img.shields.io/badge/dynamic/toml?url=https%3A%2F%2Fraw.githubusercontent.com%2FLemkinator%2FGetIcon%2Fmain%2Fgradle%2Flibs.versions.toml&query=%24.versions.kotlin&label=kotlin&color=7F52FF&logo=kotlin)](https://kotlinlang.org/) [![License](https://badgen.net/badge/license/Apache%202.0/blue)](LICENSE) [![Last commit](https://img.shields.io/github/last-commit/Lemkinator/GetIcon)](https://github.com/Lemkinator/GetIcon/commits/) [![Open issues](https://img.shields.io/github/issues-raw/Lemkinator/GetIcon?label=open%20issues)](https://github.com/Lemkinator/GetIcon/issues) [![Open pull requests](https://img.shields.io/github/issues-pr-raw/Lemkinator/GetIcon?label=open%20pull%20requests)](https://github.com/Lemkinator/GetIcon/pulls) [![Contributors](https://img.shields.io/github/contributors/Lemkinator/GetIcon)](https://github.com/Lemkinator/GetIcon/graphs/contributors) [![Repository size](https://img.shields.io/github/repo-size/Lemkinator/GetIcon)](https://github.com/Lemkinator/GetIcon) [![Lines of code](https://sloc.xyz/github/Lemkinator/GetIcon)](https://github.com/Lemkinator/GetIcon) [![Website](https://img.shields.io/website?down_color=red&down_message=offline&up_color=blue&up_message=online&url=https%3A%2F%2Fwww.leonard-lemke.com)](https://www.leonard-lemke.com/rr)

![Activity of the last 30 days](https://repobeats.axiom.co/api/embed/8f176f9ffbcaf626702cf92fd4f5a72f85df9e7b.svg)

<a href="https://codecov.io/gh/Lemkinator/GetIcon"><img src="https://codecov.io/gh/Lemkinator/GetIcon/graphs/sunburst.svg" width="260" alt="Coverage per file"></a>&nbsp;
<a href="https://www.star-history.com/?repos=Lemkinator%2FGetIcon&type=date&legend=top-left">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=Lemkinator/GetIcon&type=date&theme=dark&legend=top-left">
    <img src="https://api.star-history.com/chart?repos=Lemkinator/GetIcon&type=date&legend=top-left" width="480" alt="Star history">
  </picture>
</a>

## Credits and license

The idea comes from [GetIcon by Yanndroid](https://github.com/Yanndroid/GetIcon). Thanks to tribalfs for the design library.

[Apache License 2.0](LICENSE)
