plugins { kotlin("jvm") }
dependencies {
    api(project(":data-source-api"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
