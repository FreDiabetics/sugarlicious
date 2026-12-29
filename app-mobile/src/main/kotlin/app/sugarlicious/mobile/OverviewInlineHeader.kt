package app.sugarlicious.mobile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
internal fun OverviewInlineHeader(
    modifier: Modifier = Modifier,
    landscape: Boolean,
    landscapeScroll: ScrollState,
    glucoseContent: @Composable () -> Unit,
) {
    Box(
        modifier.then(
            if (landscape) {
                Modifier.fillMaxSize().menuScroll(landscapeScroll, app.sugarlicious.mobile.ui.theme.SugarliciousColors.Background, revealTopBackdrop = true)
            } else {
                Modifier.fillMaxWidth()
            },
        ),
        contentAlignment = if (landscape) Alignment.Center else Alignment.TopCenter,
    ) {
        glucoseContent()
    }
}
