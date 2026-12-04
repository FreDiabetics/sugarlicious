# Independent product installation

Sugarlicious and SugarWear are separate repositories and products.

## Sugarlicious

From [FreDiabetics/sugarlicious](https://github.com/FreDiabetics/sugarlicious), with one connected phone and one connected watch:

```powershell
.\gradlew.bat installSugarliciousDebug
```

Installs only Mobile and its Wear companion (`app.sugarlicious`). The optional Push catalog contains Digital, ApeX and Orbit. It never installs SugarWear or Vigil.

## SugarWear and Vigil

From a checkout of [FreDiabetics/sugarwear](https://github.com/FreDiabetics/sugarwear), with one connected watch:

```powershell
.\gradlew.bat installSugarWearDebug
```

Installs `app.sugarwear` and SugarWear's Vigil, ApeX and Orbit packages.

## Source ownership

Each checkout contains its own Gradle modules, artwork, tooling and app code. ApeX and Orbit each have separate package IDs and sources for SugarWear and Sugarlicious.

## Legacy identity migration

Existing installations under former IDs need the one-time signed migration in the Kotlin command `./gradlew :tools:maintenance:run --args="migrate-products --help"`. It preserves settings, history and decrypted credentials, then disables the old package without deleting its data. Explicit devices and cached legacy bridge APKs built with `-PlegacyProductMigration=true` are required. For SugarWear, also pass `--sugarwear-root` pointing to its independent checkout. Ordinary installers reject the legacy build flag. Native widget/complication bindings require reassignment after an identity migration; sensor pairing is preserved.
