plugins { id("com.android.application") }

val apexWff5 = providers.gradleProperty("apexWff5").map(String::toBoolean).getOrElse(false)
if (apexWff5) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/wff5"))
}

object ApexEditorOptions {
    fun apply(xml: String): String {
        val children =
            mapOf(
                "apex_complication_color_custom" to "materialAccent materialSubTheme indexInk progressGradient backgroundPattern",
                "apex_complication_color_black" to "blackAccent backgroundPattern",
                "apex_complication_color_normal" to "solidAccent backgroundPattern",
                "apex_complication_color_metallic" to "metallicAccent backgroundPattern",
            )
        // Keep the 20 available settings for distinct choices. The AMOLED index palette also supplies the hands.
        val handSwitch = Regex("""<BooleanConfiguration\b(?=[^>]*\bid="hourMinuteColor")[^>]*/>""")
        val withoutSwitch =
            handSwitch
                .replace(xml, "")
                .replace("""[CONFIGURATION.hourMinuteColor] == &quot;TRUE&quot;""", "true")
                .replace("""[CONFIGURATION.hourMinuteColor] == "TRUE"""", "true")
        val options = Regex("""<ListOption\b[^>]*/>""")
        val result =
            options.replace(withoutSwitch) { option ->
                val label = Regex("""\bdisplayName="([^"]+)"""").find(option.value)?.groupValues?.get(1)
                val ids = children[label] ?: return@replace option.value
                option.value.dropLast(2) + """ childSettingIds="$ids"/>"""
            }

        return result
    }
}

val wff5Resources = layout.buildDirectory.dir("generated/apex-wff5/res")
val generateApexWff5Resources =
    tasks.register<Sync>("generateApexWff5Resources") {
        inputs.property("apexEditorVersion", 10)
        into(wff5Resources)
        from("src/main/res") {
            filesMatching("raw/watchface.xml") {
                filter { line: String -> ApexEditorOptions.apply(line) }
            }
        }
    }

android {
    enableKotlin = false
    namespace = "app.sugarlicious.watchface.apex2"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.sugarlicious.watchfacepush.apex2"
        minSdk = if (apexWff5) 37 else 36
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
    if (apexWff5) {
        sourceSets.named("main") {
            res.directories.removeAll { file(it) == file("src/main/res") }
            res.directories.add(wff5Resources.get().asFile.path)
        }
        sourceSets.named("debug") { manifest.srcFile("src/wff5/AndroidManifest.xml") }
        sourceSets.named("release") { manifest.srcFile("src/wff5/AndroidManifest.xml") }
    }
}
if (apexWff5) {
    apply(from = "../wff5-editor.gradle.kts")
    tasks.named("preBuild") { dependsOn(generateApexWff5Resources) }
}

configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") ||
        name.endsWith("CompileClasspath")
    ) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
}
