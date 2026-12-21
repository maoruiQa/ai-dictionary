package dev.aidict.app.ui.theme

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider

private val Light = lightColorScheme(
    primary = Color(0xFF2F5DA8), onPrimary = Color.White, primaryContainer = Color(0xFFD8E2FF),
    secondary = Color(0xFF5A6E3A), tertiary = Color(0xFF8A4F6E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFADC6FF), onPrimary = Color(0xFF002E69), primaryContainer = Color(0xFF16448F),
    secondary = Color(0xFFC0D59A), tertiary = Color(0xFFFFB0D3),
)

/** 已验证（来自词典）/ AI 生成 / 未经验证 的配色，界面统一使用。 */
object Marks {
    val verified = Color(0xFF2E7D32)
    val ai = Color(0xFF6A5ACD)
    val warning = Color(0xFFE65100)
}

@Composable
fun AiDictTheme(theme: String = "system", fontScale: Float = 1f, content: @Composable () -> Unit) {
    val dark = when (theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontScale)) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
