package app.sugarlicious.mobile

import app.sugarlicious.mobile.ui.theme.SugarliciousColorRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuColorVisibilityTest {
    @Test
    fun `cgm specific color controls hide with cgm graph`() {
        assertFalse(
            colorRoleVisible(
                SugarliciousColorRole.CGM_DOT_IN_RANGE,
                showCgmGraph = false,
                showMetabolicGraph = false,
            ),
        )
        assertFalse(
            colorRoleVisible(
                SugarliciousColorRole.RANGE_IN_RANGE,
                showCgmGraph = false,
                showMetabolicGraph = false,
            ),
        )
        assertTrue(
            colorRoleVisible(
                SugarliciousColorRole.PROGRESS_IN_RANGE,
                showCgmGraph = false,
                showMetabolicGraph = false,
            ),
        )
        assertTrue(
            colorRoleVisible(
                SugarliciousColorRole.GRAPH_BACKGROUND,
                showCgmGraph = false,
                showMetabolicGraph = true,
            ),
        )
        assertFalse(
            colorRoleVisible(
                SugarliciousColorRole.GRAPH_BACKGROUND,
                showCgmGraph = false,
                showMetabolicGraph = false,
            ),
        )
    }
}
