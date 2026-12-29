plugins { id("com.android.application") }

val orbitWff5 = providers.gradleProperty("orbitWff5").map(String::toBoolean).getOrElse(false)
if (orbitWff5) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/wff5"))
}

// Reuse the same rendering and option IDs. API 37 adds conditional editor settings.
val wff5Resources = layout.buildDirectory.dir("generated/orbit-wff5/res")
val generateOrbitWff5Resources =
    tasks.register<Sync>("generateOrbitWff5Resources") {
        val modeSettings =
            mapOf(
                "orbit_style_normal" to "metallicBackground progressGradient",
                "orbit_style_custom" to "primary secondary tertiary dialInk progressGradient",
                "orbit_style_black" to "orbitBlack referenceProgress",
            )
        val modeOption = Regex("""<ListOption\b(?=[^>]*\bdisplayName="(orbit_style_(?:normal|custom|black))")[^>]*?\s*/>""")
        val progress = Regex("""<ListConfiguration\b(?=[^>]*\bid="progressGradient")[^>]*>.*?</ListConfiguration>""")
        val gradients = Regex("""<ListOption\b(?=[^>]*\bid="(?:TRUE|indicatorGradient)")[^>]*/>""")
        val backgrounds = Regex("""<ColorConfiguration\b(?=[^>]*\bid="metallicBackground")[^>]*>.*?</ColorConfiguration>""")
        val backgroundOption = Regex("""<ColorOption\b(?![^>]*\bid="bunt")[^>]*/>""")
        inputs.property("modeSettings", modeSettings)
        into(wff5Resources)
        from("src/main/res") {
            filesMatching("raw/watchface.xml") {
                filter { line: String ->
                    val options =
                        line.replace(modeOption) {
                            it.value.dropLast(2).trimEnd() + """ childSettingIds="${modeSettings.getValue(it.groupValues[1])}"/>"""
                        }
                    val withAccent =
                        backgrounds.replace(options) { palette ->
                            backgroundOption.replace(palette.value) { option ->
                                option.value.dropLast(2).trimEnd() + """ childSettingIds="normalAccent"/>"""
                            }
                        }
                    val reference = progress.find(withAccent)?.value ?: return@filter withAccent
                    val simple = gradients.replace(reference, "").replace("""id="progressGradient"""", """id="referenceProgress"""")
                    val selector = """([CONFIGURATION.orbitDisplayMode] == &quot;black&quot; ? [CONFIGURATION.referenceProgress] : [CONFIGURATION.progressGradient])"""
                    withAccent.replace("[CONFIGURATION.progressGradient]", selector).replace(reference, reference + simple)
                }
            }
        }
    }

android {
    enableKotlin = false
    namespace = "app.sugarlicious.watchface.orbit2"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.sugarlicious.watchfacepush.orbit2"
        minSdk = if (orbitWff5) 37 else 36
        targetSdk = 37
        versionCode = rootProject.extra["sugarliciousSuiteVersionCode"] as Int
        versionName = rootProject.extra["sugarliciousSuiteVersionName"] as String
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { buildConfig = false }
    packaging { resources.excludes += setOf("kotlin/**", "META-INF/*.version", "META-INF/*.kotlin_module") }
    lint { checkReleaseBuilds = false }
    if (orbitWff5) {
        sourceSets.named("main") {
            res.directories.removeAll { file(it) == file("src/main/res") }
            res.directories.add(wff5Resources.get().asFile.path)
        }
        sourceSets.named("debug") { manifest.srcFile("src/wff5/AndroidManifest.xml") }
        sourceSets.named("release") { manifest.srcFile("src/wff5/AndroidManifest.xml") }
    }
}
if (orbitWff5) {
    apply(from = "../wff5-editor.gradle.kts")
    tasks.named("preBuild") { dependsOn(generateOrbitWff5Resources) }
}

configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") ||
        name.endsWith("CompileClasspath")
    ) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
}
