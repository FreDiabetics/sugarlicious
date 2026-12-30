plugins {
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.android.application")
}

val generatedAnalogPreviewRes = layout.buildDirectory.dir("generated/sugarliciousAnalogPreviewRes")
val generatedOrbitPreviewRes = layout.buildDirectory.dir("generated/orbitPreviewRes")
val generatedFacePreviews = layout.buildDirectory.dir("generated/watchFacePreviews")
val syncFacePreviews =
    tasks.register<Sync>("syncFacePreviews") {
        val sources =
            mapOf(
                "sugarlicious-apex2" to "apex_catalog_preview.png",
                "sugarlicious-orbit2" to "orbit_catalog_preview.png",
                "sugarlicious-vigil" to "preview.png",
                "sugarlicious-axis" to "preview.png",
                "sugarlicious-pulse" to "preview.png",
                "sugarlicious-atlas" to "preview.png",
                "sugarlicious-aktiv" to "preview.png",
                "sugarlicious-tinte" to "preview.png",
                "sugarlicious-simpleultra" to "preview.png",
                "sugarlicious-aapsv4" to "preview.png",
            )
        sources.forEach { (module, preview) ->
            from(rootProject.file("watchfaces/$module/src/main/res/drawable-nodpi/$preview")) {
                rename { "face_${module.removePrefix("sugarlicious-")}_preview.png" }
            }
        }
        into(generatedFacePreviews.map { it.dir("drawable-nodpi") })
    }
val generatedNativeSlotRes = layout.buildDirectory.dir("generated/nativeWatchSlotRes")
val nativeSlotSources =
    mapOf(
        "apex" to rootProject.file("watchfaces/sugarlicious-analog/src/main/res/raw/watchface.xml"),
        "orbit" to rootProject.file("watchfaces/sugarlicious-orbit/src/main/res/raw/watchface.xml"),
    )
val syncNativeWatchSlots =
    tasks.register("syncNativeWatchSlots") {
        val sourceFiles = nativeSlotSources
        val targetDirectory = generatedNativeSlotRes
        inputs.files(sourceFiles.values)
        inputs.files(sourceFiles.values.map { it.parentFile.parentFile.resolve("values") })
        outputs.dir(targetDirectory)
        doLast {
            val factory =
                javax.xml.parsers.DocumentBuilderFactory
                    .newInstance()
            sourceFiles.forEach { (name, source) ->
                val displayNames =
                    source.parentFile.parentFile
                        .resolve("values")
                        .listFiles { file -> file.extension == "xml" }
                        .orEmpty()
                        .flatMap { file ->
                            val labels = factory.newDocumentBuilder().parse(file).getElementsByTagName("string")
                            (0 until labels.length).map { index ->
                                val element = labels.item(index) as org.w3c.dom.Element
                                element.getAttribute("name") to element.textContent
                            }
                        }.toMap()
                val input = factory.newDocumentBuilder().parse(source)
                val output = factory.newDocumentBuilder().newDocument()
                val root = output.createElement("WatchFaceSlots")
                output.appendChild(root)
                val colorConfigurations = input.getElementsByTagName("ColorConfiguration")
                (0 until colorConfigurations.length).forEach { colorIndex ->
                    root.appendChild(output.importNode(colorConfigurations.item(colorIndex), true))
                }
                val listConfigurations = input.getElementsByTagName("ListConfiguration")
                (0 until listConfigurations.length).forEach { index ->
                    val config = listConfigurations.item(index) as org.w3c.dom.Element
                    if (config.getAttribute("id") in setOf("complicationColorStyle", "orbitDisplayMode") || config.getAttribute("id").startsWith("outer_progress_")) {
                        root.appendChild(output.importNode(config, false))
                    }
                }
                val references = input.getElementsByTagName("Reference")
                (0 until references.length).forEach { index ->
                    val reference = references.item(index) as org.w3c.dom.Element
                    if (reference.getAttribute("name").startsWith(name)) {
                        root.appendChild(output.importNode(reference.parentNode, true))
                    }
                }
                val scene = input.getElementsByTagName("Scene").item(0) as org.w3c.dom.Element
                val slots = scene.getElementsByTagName("ComplicationSlot")
                (0 until slots.length).forEach { index ->
                    val slot = slots.item(index) as org.w3c.dom.Element
                    if (slot.getAttribute("isCustomizable") == "TRUE") {
                        val copy = output.importNode(slot, false) as org.w3c.dom.Element
                        copy.setAttribute("displayName", displayNames[slot.getAttribute("displayName")] ?: slot.getAttribute("displayName"))
                        (0 until slot.childNodes.length).forEach { childIndex ->
                            val child = slot.childNodes.item(childIndex)
                            if (child.nodeName.startsWith("Bounding") || child.nodeName == "DefaultProviderPolicy" || child.nodeName == "Complication") copy.appendChild(output.importNode(child, true))
                        }
                        root.appendChild(copy)
                    }
                }
                val target = targetDirectory.get().file("raw/native_${name}_slots.xml").asFile
                target.parentFile.mkdirs()
                javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(
                    javax.xml.transform.dom
                        .DOMSource(output),
                    javax.xml.transform.stream
                        .StreamResult(target),
                )
            }
        }
    }
val syncOrbitPreviewAsset =
    tasks.register<Sync>("syncOrbitPreviewAsset") {
        from(rootProject.file("watchfaces/sugarlicious-orbit/src/main/res/drawable-nodpi")) {
            include("orbit_catalog_preview.png", "orbit_custom_hour_4.png", "orbit_custom_minute_4.png", "orbit_custom_hub_4.png", "minimal_analog_seconds.png")
        }
        from(rootProject.file("watchfaces/sugarlicious-orbit/src/main/res/drawable-nodpi")) {
            val artwork =
                mapOf(
                    "ultra_metal_bg_10.png" to "orbit_preview_background.png",
                    "hour_indices.png" to "orbit_preview_indices.png",
                    "orbit_graph_panel.png" to "orbit_preview_graph.png",
                )
            include(artwork.keys)
            rename { artwork.getValue(it) }
        }
        into(generatedOrbitPreviewRes.map { it.dir("drawable-nodpi") })
    }
val syncSugarliciousAnalogPreviewAssets =
    tasks.register<Sync>("syncSugarliciousAnalogPreviewAssets") {
        from(rootProject.file("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi/apex_catalog_preview.png"))
        from(rootProject.file("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi")) {
            include("hour_hand_transparent.png", "minute_hand_transparent.png", "second_hand_transparent.png")
            rename { "apex_preview_${it.replace("_transparent", "")}" }
        }
        from(rootProject.file("watchfaces/sugarlicious-analog/src/main/res/drawable-nodpi")) {
            val artwork =
                mapOf(
                    "sugarlicious_analog_template.png" to "apex_preview_background.png",
                    "hour_indices.png" to "apex_preview_indices.png",
                    "apex_graph_panel.png" to "apex_preview_graph.png",
                )
            include(artwork.keys)
            rename { artwork.getValue(it) }
        }
        into(generatedAnalogPreviewRes)
        eachFile { path = "drawable-nodpi/$name" }
        includeEmptyDirs = false
    }

android {
    buildFeatures { compose = true }

    namespace = "app.sugarlicious.mobile"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }
    defaultConfig {
        applicationId = "app.sugarlicious"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = rootProject.extra["sugarliciousSuiteVersionCode"] as Int
        versionName = rootProject.extra["sugarliciousSuiteVersionName"] as String
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    sourceSets["main"].res.directories.add(generatedAnalogPreviewRes.get().asFile.path)
    sourceSets["main"].res.directories.add(generatedOrbitPreviewRes.get().asFile.path)
    sourceSets["main"].res.directories.add(generatedFacePreviews.get().asFile.path)
    sourceSets["main"].res.directories.add(generatedNativeSlotRes.get().asFile.path)
}

tasks.matching { task -> task.name == "preBuild" }.configureEach {
    dependsOn(syncSugarliciousAnalogPreviewAssets)
    dependsOn(syncOrbitPreviewAsset)
    dependsOn(syncFacePreviews)
    dependsOn(syncNativeWatchSlots)
}

dependencies {
    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-compiler:2.61")
    implementation("androidx.core:core:1.20.0")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation(project(":data-source-therapy"))
    implementation(project(":data-source-manufacturer"))
    implementation(project(":data-source-external"))
    implementation(project(":wear-protocol"))
    implementation(project(":wear-storage"))
    implementation(project(":ui-shared"))
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
