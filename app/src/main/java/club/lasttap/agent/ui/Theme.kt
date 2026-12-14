package club.lasttap.agent.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Brand = Color(0xFF0B7A5B)
private val BrandDark = Color(0xFF7FD8B6)
private val Accent = Color(0xFFF2A900)

private val Light = lightColorScheme(primary = Brand, secondary = Accent, tertiary = Color(0xFF3D5AFE))
private val Dark = darkColorScheme(primary = BrandDark, secondary = Accent, tertiary = Color(0xFF8C9EFF))

@Composable
fun LastTapTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Fixed colour for "cheapest" so it reads the same in every theme. */
val SavingsGreen = Color(0xFF1B8A5A)
