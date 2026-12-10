package app.allbooks

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Фірмова схема: один червоний акцент всюди (світла тема). */
fun brandLightScheme(): ColorScheme = lightColorScheme(
    primary = Color(0xFFE53935),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD6),
    onPrimaryContainer = Color(0xFF410002)
)

/** Фірмова схема: один червоний акцент всюди (темна тема). */
fun brandDarkScheme(): ColorScheme = darkColorScheme(
    primary = Color(0xFFFF8A80),
    onPrimary = Color(0xFF690005),
    primaryContainer = Color(0xFF93000A),
    onPrimaryContainer = Color(0xFFFFDAD6)
)

/**
 * Тема застосунку.
 * dark    – темна тема;
 * amoled  – чисто чорний фон у темній темі (економить батарею на OLED);
 * dynamic – кольори з шпалер (Material You, Android 12+);
 * brand   – фірмова червона схема замість системної (діє, коли dynamic вимкнено).
 */
@Composable
fun AllBooksTheme(
    dark: Boolean,
    amoled: Boolean = false,
    dynamic: Boolean = false,
    brand: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val useDynamic = dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var scheme: ColorScheme = when {
        useDynamic && dark -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        brand && dark -> brandDarkScheme()
        brand -> brandLightScheme()
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }

    if (dark && amoled) {
        scheme = scheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainer = Color(0xFF0B0B0B),
            surfaceContainerLow = Color.Black
        )
    }

    MaterialTheme(colorScheme = scheme, content = content)
}
