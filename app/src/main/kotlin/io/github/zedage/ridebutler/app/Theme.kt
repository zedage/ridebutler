package io.github.zedage.ridebutler.app

import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.zedage.ridebutler.core.Category

// Strong contrast: read in the sun, through a visor
private val light = lightColorScheme(
    primary = Color(0xFF0B4F6C), onPrimary = Color.White, primaryContainer = Color(0xFFCDE7F5), onPrimaryContainer = Color(0xFF001E2C),
    background = Color.White, onBackground = Color.Black, surface = Color.White, onSurface = Color.Black, surfaceVariant = Color(0xFFE3E9EC), onSurfaceVariant = Color(0xFF333B40), error = Color(0xFFC62828),
)
private val dark = darkColorScheme(
    primary = Color(0xFF8CCFF0), onPrimary = Color(0xFF00344A), primaryContainer = Color(0xFF0B4F6C), onPrimaryContainer = Color(0xFFCDE7F5),
    background = Color.Black, onBackground = Color.White, surface = Color(0xFF101416), onSurface = Color.White, surfaceVariant = Color(0xFF2A3236), onSurfaceVariant = Color(0xFFCDD5DA), error = Color(0xFFFF8A80),
)

/** Colours of the app and the map. Light first: the dark map is hard to read in the sun. */
enum class ColorMode(@get:StringRes val label: Int) { LIGHT(R.string.light), DARK(R.string.dark), PHONE(R.string.like_phone) }

@Composable
fun ColorMode.isDark(): Boolean = when (this) {
    ColorMode.LIGHT -> false
    ColorMode.DARK -> true
    ColorMode.PHONE -> isSystemInDarkTheme()
}

@Composable
fun AppTheme(isDark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isDark) dark else light, content = content)

val Category.color: Color
    get() = when (this) {
        Category.FUEL -> Color(0xFFC62828)
        Category.FOOD -> Color(0xFFB45309)
        Category.SHOP -> Color(0xFF15803D)
        Category.SLEEP -> Color(0xFF4338CA)
    }

val Category.icon: Int
    get() = when (this) {
        Category.FUEL -> R.drawable.ic_fuel
        Category.FOOD -> R.drawable.ic_food
        Category.SHOP -> R.drawable.ic_shop
        Category.SLEEP -> R.drawable.ic_sleep
    }

val Category.label: Int
    get() = when (this) {
        Category.FUEL -> R.string.fuel
        Category.FOOD -> R.string.food
        Category.SHOP -> R.string.shop
        Category.SLEEP -> R.string.sleep
    }
