package app.focusly

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF7DDC5A)

@Composable
fun FocusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color(0xFF0B1A07),
            background = Color(0xFF0F1210),
            surface = Color(0xFF0F1210),
            surfaceVariant = Color(0xFF181D19),
        ),
        content = content,
    )
}
