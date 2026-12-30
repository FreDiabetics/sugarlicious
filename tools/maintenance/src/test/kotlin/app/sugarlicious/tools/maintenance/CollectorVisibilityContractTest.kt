package app.sugarlicious.tools.maintenance

import app.sugarlicious.tools.maintenance.watchface.all
import app.sugarlicious.tools.maintenance.watchface.attr
import app.sugarlicious.tools.maintenance.watchface.parseXml
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CollectorVisibilityContractTest {
    @Test fun `Wear can resolve only the explicit SugarWear package and uses its protected read permission`() {
        val root = Path.of(System.getProperty("maintenance.repositoryRoot"))
        val manifest = parseXml(root.resolve("app-wear/src/main/AndroidManifest.xml"))
        val authorities = manifest.all("./queries/provider").flatMap { it.attr("android:authorities").split(';') }
        val packages = manifest.all("./queries/package").map { it.attr("android:name") }
        assertFalse("app.sugarwear.readings" in authorities)
        assertEquals(listOf("app.sugarwear"), packages.filter { it.startsWith("app.sugarwear") })
        val permissions = manifest.all("./uses-permission").map { it.attr("android:name") }
        assertEquals(listOf("app.sugarwear.permission.READ_G7_DATA"), permissions.filter { it.startsWith("app.sugarwear.") })
        assertFalse(permissions.any { it.startsWith("android.permission.BLUETOOTH") })
        assertFalse(manifest.all("./queries/intent/action").any { it.attr("android:name").startsWith("app.sugarwear.") })
    }
}
