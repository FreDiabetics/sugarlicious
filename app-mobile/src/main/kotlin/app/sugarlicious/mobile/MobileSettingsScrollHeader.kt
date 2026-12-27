package app.sugarlicious.mobile

internal data class SettingsScrollHeaderState(
    val titleAlpha: Float,
    val titleOffsetDp: Float,
    val backCircleAlpha: Float,
    val titleScale: Float,
    val collapseFraction: Float,
)

internal fun settingsScrollHeaderState(scrollDp: Float, titleHeightDp: Float, firstCardTopDp: Float, compactHeightDp: Float = 56f): SettingsScrollHeaderState {
    val scroll = scrollDp.coerceAtLeast(0f)
    val collapseDistance = (titleHeightDp - compactHeightDp).coerceAtLeast(0f)
    val progress = if (collapseDistance > 0f) (scroll / collapseDistance).coerceIn(0f, 1f) else 1f
    val pastHeader = (scroll - collapseDistance).coerceAtLeast(0f)
    return SettingsScrollHeaderState(
        titleAlpha = (1f - pastHeader / 8f).coerceIn(0f, 1f),
        titleOffsetDp = collapseDistance * .5f * progress,
        backCircleAlpha = (1f - (firstCardTopDp - compactHeightDp - scroll) / 24f).coerceIn(0f, 1f),
        titleScale = 1f - (1f - 20f / 34f) * progress,
        collapseFraction = progress,
    )
}

internal data class SettingsCompactTitleLayout(
    val startDp: Float,
    val widthDp: Float,
    val heightDp: Float,
)

internal fun settingsCompactTitleLayout(availableWidthDp: Float, textHeightDp: Float, startDp: Float = 64f): SettingsCompactTitleLayout =
    SettingsCompactTitleLayout(startDp, (availableWidthDp - startDp - 16f).coerceAtLeast(1f), (textHeightDp + 16f).coerceAtLeast(56f))

internal data class SettingsSubmenuHeaderState(
    val compactTitleAlpha: Float,
    val expandedTitleAlpha: Float,
    val backCircleAlpha: Float,
    val compactTitleOffsetDp: Float,
    val rowOffsetDp: Float,
    val expandedTitleTopDp: Float,
)

internal const val SETTINGS_SUBMENU_CARD_GAP_DP = 8f

internal fun settingsSubmenuExpansionTarget(expansionDp: Float, initialDp: Float, maximumDp: Float): Float =
    when {
        expansionDp > initialDp -> maximumDp
        expansionDp < initialDp -> 0f
        else -> initialDp
    }

/** A single gesture stops at the compact title before it can move into the next region. */
internal fun settingsTitleStop(start: Int, stop: Int, delta: Float, tolerance: Int): Int? =
    when {
        delta > 0f && start > stop + tolerance -> stop
        delta < 0f && start < stop - tolerance -> stop
        else -> null
    }

/** Back and compact title travel together just above the first card during expansion. */
internal fun settingsSubmenuHeaderState(
    scrollDp: Float,
    expansionDp: Float,
    maximumExpansionDp: Float,
    expandedTitleHeightDp: Float = 0f,
): SettingsSubmenuHeaderState {
    val scroll = scrollDp.coerceAtLeast(0f)
    val expansion = (expansionDp / maximumExpansionDp.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val rowOffset = (expansionDp - scroll).coerceAtLeast(0f)
    val compact = (1f - scroll / 8f).coerceIn(0f, 1f) * (1f - expansion / .25f).coerceIn(0f, 1f)
    val expandedFade =
        ((expansion - .25f) / .5f).coerceIn(0f, 1f) *
            (1f - scroll / (expansionDp * .7f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val titleRoom = rowOffset - expandedTitleHeightDp
    val fitFade = if (expandedTitleHeightDp > 0f) (titleRoom / 24f).coerceIn(0f, 1f) else 1f
    val titleTop = (titleRoom / 2f).coerceAtLeast(0f)
    val circle = ((scroll - 6f) / 10f).coerceIn(0f, 1f)
    return SettingsSubmenuHeaderState(compact, minOf(expandedFade, fitFade), circle, 0f, rowOffset, titleTop)
}
