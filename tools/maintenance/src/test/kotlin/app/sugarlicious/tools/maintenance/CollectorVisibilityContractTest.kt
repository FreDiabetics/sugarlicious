package app.sugarlicious.tools.maintenance

import app.sugarlicious.tools.maintenance.watchface.all
import app.sugarlicious.tools.maintenance.watchface.attr
import app.sugarlicious.tools.maintenance.watchface.parseXml
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertFalse

class CollectorVisibilityContractTest {
    @Test fun `Wear has no visibility queries for the standalone collector`() {
        val root = Path.of(System.getProperty("maintenance.repositoryRoot"))
        val manifest = parseXml(root.resolve("app-wear/src/main/AndroidManifest.xml"))
        val authorities = manifest.all("./queries/provider").flatMap { it.attr("android:authorities").split(';') }
        val packages = manifest.all("./queries/package").map { it.attr("android:name") }
        assertFalse("app.sugarwear.readings" in authorities)
        assertFalse("app.sugarwear" in packages)
    }
}
