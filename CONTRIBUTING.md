# How to contribute

Search the [issues](https://github.com/D3SOX/pdf-docket/issues) before opening a new one for a bug, an idea or a question.

- **New features.** Open an issue first and wait for approval before you build one. That is decided case by case, mostly by how many people would use it.
- **Bug fixes.** Open a pull request and mention the issue it fixes.
- **Translations.** They are in `app/src/main/res/values-<language>/strings.xml`. Open a pull request with new or better ones.

You need JDK 21. Before you open a pull request, build the app and run the checks:

```sh
./gradlew assembleDebug
./gradlew detekt lintDebug testDebugUnitTest
```
