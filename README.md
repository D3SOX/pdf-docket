<h1><img src="website/logo.svg" alt="" width="40" height="40" align="left">PDF Docket</h1>

An Android app that stores your PDF tickets, passes and certificates and shows their barcodes in fullscreen.

<p>
  <a href="https://f-droid.org/packages/me.d3sox.pdfwallet/"><img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="80"></a><!--
  --><a href="https://fdroid.link/#https://pdf-docket.d3sox.me/repo?fingerprint=5DE94793532B65A47FF529D0BA9254338AA3879BF3C696AEFA3FAF56D05D08BB"><img src="website/fdroid-repo-badge.svg" alt="Add our F-Droid repo" height="80"></a><!--
  --><a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/D3SOX/pdf-docket"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a><!--
  --><a href="https://pdf-docket.d3sox.me/#play-test"><img src="website/play-test-badge.svg" alt="Join the test on Google Play" height="80"></a>
</p>

F-Droid builds each release from source and publishes it a few days later. To get new versions on release day, add this project's own F-Droid repository with the second badge. New versions also appear on [GitHub Releases](https://github.com/D3SOX/pdf-docket/releases) right away.

To join the Google Play closed test, first [join the tester group](https://groups.google.com/g/d3sox-apps-testers), then [opt in on Google Play](https://play.google.com/apps/testing/me.d3sox.pdfwallet) with the same Google account. Please stay opted in for at least 14 days, try the app and send feedback via [GitHub Issues](https://github.com/D3SOX/pdf-docket/issues). Google Play, F-Droid and GitHub builds share one signing key, so you can switch between them without reinstalling the app.

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Document list"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Barcode in fullscreen"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Barcode and PDF in split screen"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="200" alt="Dark mode">

## Why this fork

PDF Wallet was open source until its author, Michael Troger, archived [the original repository](https://github.com/michaeltroger/pdfwallet-android) and continued the app as the proprietary PDFWallet Vault. Its paid "Pro" features moved behind an in-app purchase.

PDF Docket is a fork of the last open source version and stays under the GPLv3. It has its own interface built with Jetpack Compose and Material 3, and includes the former Pro features for free: tags, tag filters, inverted PDF colors in dark mode, a forced light or dark theme and half-size barcodes.

## Features

- Import one or several PDFs at once, or open them with PDF Docket from a file browser, email client or web browser, and optionally delete the original files after importing.
- Detect QR, Aztec, DataMatrix, PDF417, UPC-A, UPC-E, EAN-8, EAN-13, Code 39, Code 93, Code 128, ITF and Codabar barcodes and show them in fullscreen.
- Choose which of a document's barcodes to show when it has several.
- Swipe between documents and switch between the barcode and the PDF, or show both in split screen. In split screen, the PDF turns to the page of the barcode you swipe to, and the barcode only takes the space it needs until you drag the divider.
- Double-tap a barcode to turn it by 90°, hide the view switcher, fit PDF pages to the width, or turn the screen and pin the app before handing your phone over.
- Reopen a document at the barcode and page you left it on.
- Tag documents and give each tag an icon, and add a note such as a seat or booking number.
- Search documents by name or note, sort them by import date, upcoming date (from reminders and archive dates), name or file size, or drag them into your own order, and show them as a grid or a list.
- Select several documents to tag, share or delete them together.
- Archive documents to hide them from the list without deleting them, or pick a date for the app to archive a document automatically and remind you the day before.
- Set a reminder on a document, e.g. for the day of an event, with an optional time.
- Add a document to the home screen as a shortcut, or as a widget that shows its barcode or first page, or open it from a Quick Settings tile.
- See the document list and the open document side by side on tablets and unfolded foldables.
- Back up all documents and tags to a password-encrypted file and restore them on another device.
- Open password protected PDFs and lock the app with biometrics or the device PIN.
- Use a light or dark theme, in blue or in your system colors on Android 12 and later.
- Work offline, with no internet permission, ads or tracking.

## Building

The app requires JDK 21 to build and runs on Android 7.0 or later.

```sh
./gradlew assembleDebug
./gradlew detekt lintDebug testDebugUnitTest
```

To publish a release, bump `versionCode` and `versionName` in `app/build.gradle.kts` and write the F-Droid and Google Play release notes in plain text, at most 500 characters, to `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. Then push a matching annotated version tag. Its message becomes the changelog of the GitHub release. The release workflow builds the signed APK and App Bundle, creates the GitHub release and updates the F-Droid repository.

```sh
git tag -a v1.1.0 -F changelog.md && git push origin v1.1.0
```

## License

GNU General Public License v3.0. See [LICENSE](LICENSE).
