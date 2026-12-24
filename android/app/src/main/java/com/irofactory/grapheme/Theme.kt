package com.irofactory.grapheme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Mismos valores que frontend/src/theme/tokens.css: sello de tinta carmín sobre pizarra fría.
// --muted no se usa para texto porque no alcanza contraste AA sobre el fondo.
private val Light = lightColorScheme(
    primary = Color(0xFFA8102A), onPrimary = Color(0xFFFDEEEF),
    secondaryContainer = Color(0xFFA8102A), onSecondaryContainer = Color(0xFFFDEEEF),
    background = Color(0xFFE1E3E8), onBackground = Color(0xFF1E2027),
    surface = Color(0xFFF6F7F9), onSurface = Color(0xFF1E2027),
    surfaceVariant = Color(0xFFEEF0F3), onSurfaceVariant = Color(0xFF565A63),
    outline = Color(0xFF83878F), outlineVariant = Color(0xFFD1D4DA),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFE63950), onPrimary = Color(0xFF14151A),
    secondaryContainer = Color(0xFFE63950), onSecondaryContainer = Color(0xFF14151A),
    background = Color(0xFF101116), onBackground = Color(0xFFE6E8ED),
    surface = Color(0xFF1E2026), onSurface = Color(0xFFE6E8ED),
    surfaceVariant = Color(0xFF26282F), onSurfaceVariant = Color(0xFFB1B5BE),
    outline = Color(0xFF80848D), outlineVariant = Color(0xFF2E313A),
)

@Composable
fun GraphemeTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

class Category(val label: String, val light: Color, val dark: Color)

val CATEGORIES = mapOf(
    "People" to Category("Personas", Color(0xFF4A3AA7), Color(0xFF9085E9)),
    "Body" to Category("Cuerpo", Color(0xFFE34948), Color(0xFFE66767)),
    "Places" to Category("Lugares", Color(0xFF2A78D6), Color(0xFF3987E5)),
    "Nature" to Category("Naturaleza", Color(0xFF008300), Color(0xFF35B435)),
    "Food" to Category("Comida", Color(0xFFEB6834), Color(0xFFD95926)),
    "Animals" to Category("Animales", Color(0xFFEDA100), Color(0xFFC98500)),
    "Objects" to Category("Objetos", Color(0xFF1BAF7A), Color(0xFF199E70)),
    "Actions" to Category("Acciones", Color(0xFFE87BA4), Color(0xFFD55181)),
    "Abstract" to Category("Abstracto", Color(0xFF928C7D), Color(0xFF85806F)),
)
