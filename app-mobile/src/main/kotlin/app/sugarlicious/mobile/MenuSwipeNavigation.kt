package app.sugarlicious.mobile

import kotlin.math.abs

internal fun menuSwipeTarget(
    screen: DashboardScreen,
    deltaX: Float,
    deltaY: Float,
    minimumDistancePx: Float,
): DashboardScreen? {
    if (abs(deltaX) < minimumDistancePx) return null
    if (abs(deltaX) <= abs(deltaY) * 1.25f) return null

    return if (deltaX < 0f) {
        when (screen) {
            DashboardScreen.OVERVIEW -> DashboardScreen.WATCH
            DashboardScreen.WATCH -> DashboardScreen.SETTINGS
            DashboardScreen.SETTINGS -> null
        }
    } else {
        when (screen) {
            DashboardScreen.OVERVIEW -> null
            DashboardScreen.WATCH -> DashboardScreen.OVERVIEW
            DashboardScreen.SETTINGS -> DashboardScreen.WATCH
        }
    }
}
