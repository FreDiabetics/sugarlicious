package app.sugarlicious.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun SugarliciousTheme(content: @Composable () -> Unit) {
    val palette = SugarliciousColors.palette
    val menu = rememberMobileMenuScheme(!palette.isLight)
    val colorScheme =
        menu.scheme.copy(
            background = SugarliciousColors.Background,
            onBackground = SugarliciousColors.TextPrimary,
            surface = SugarliciousColors.Surface,
            onSurface = SugarliciousColors.TextPrimary,
            surfaceVariant = SugarliciousColors.SurfaceHigh,
            onSurfaceVariant = SugarliciousColors.TextSecondary,
            outline = SugarliciousColors.Border,
            error = SugarliciousColors.Red,
            onError = SugarliciousColors.OnPrimary,
        )
    CompositionLocalProvider(LocalSystemAccentEnabled provides menu.systemAccent) {
        app.sugarlicious.mobile.OneUiPressFeedback(!palette.isLight) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = SugarliciousTypography,
                shapes = SugarliciousShapes,
                content = content,
            )
        }
    }
}
