package app.sugarlicious.mobile

import app.sugarlicious.mobile.ui.theme.SugarliciousColorRole
import app.sugarlicious.model.AppearanceMode

private val cgmGraphColorRoles =
    setOf(
        SugarliciousColorRole.RANGE_LOW,
        SugarliciousColorRole.RANGE_VERY_LOW,
        SugarliciousColorRole.GLUCOSE_VERY_LOW,
        SugarliciousColorRole.RANGE_IN_RANGE,
        SugarliciousColorRole.RANGE_HIGH,
        SugarliciousColorRole.RANGE_VERY_HIGH,
        SugarliciousColorRole.GLUCOSE_VERY_HIGH,
        SugarliciousColorRole.TARGET_BAND,
        SugarliciousColorRole.CGM_DOT_LOW,
        SugarliciousColorRole.CGM_DOT_VERY_LOW,
        SugarliciousColorRole.CGM_DOT_IN_RANGE,
        SugarliciousColorRole.CGM_DOT_HIGH,
        SugarliciousColorRole.CGM_DOT_VERY_HIGH,
        SugarliciousColorRole.GRAPH_DIVIDER,
        SugarliciousColorRole.GRAPH_BORDER,
        SugarliciousColorRole.GRAPH_SIGNAL_LOSS,
        SugarliciousColorRole.GRAPH_VERY_LOW_LINE,
        SugarliciousColorRole.GRAPH_VERY_HIGH_LINE,
    )

internal fun colorRoleVisible(
    role: SugarliciousColorRole,
    showCgmGraph: Boolean,
    showMetabolicGraph: Boolean,
    isLight: Boolean = false,
): Boolean {
    if (!role.configurable) return false
    if (!showCgmGraph && role in cgmGraphColorRoles) return false
    return role != SugarliciousColorRole.GRAPH_BACKGROUND || showCgmGraph || showMetabolicGraph
}

internal fun graphAppearanceKey(mode: AppearanceMode, suffix: String): String = "cgm.${mode.storageKey}.$suffix"
