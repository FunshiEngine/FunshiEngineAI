package app.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Tema de la app (P3): superficies **neutras** y el color de acento del
 * usuario sólo en acciones y selección.
 *
 * Antes se pasaba sólo `primary` a `darkColorScheme`/`lightColorScheme`, y el
 * resto venía de la paleta violeta por defecto de Material: el ítem
 * seleccionado quedaba violeta sobre violeta (ilegible) y los títulos
 * apagados. Acá todo el esquema sale del acento con contraste comprobado
 * (ver `ThemeTest`).
 */
object AppTheme {

    /** Esquema completo a partir del modo y del acento (ARGB). */
    fun esquema(dark: Boolean, accentArgb: Int): ColorScheme {
        val accent = Color(accentArgb)
        return if (dark) oscuro(accent) else claro(accent)
    }

    private fun oscuro(accent: Color): ColorScheme {
        val fondo = Color(0xFF1A1B1F)          // contenido
        val barra = Color(0xFF131417)          // sidebar, un tono más oscuro
        val onSurface = Color(0xFFE7E7EC)
        // Un acento oscuro (p. ej. #6200EE) no se lee como texto sobre fondo
        // oscuro: se aclara hasta tener contraste suficiente.
        val primary = conContraste(accent, fondo, minimo = 4.5, haciaClaro = true)
        val seleccion = accent.copy(alpha = 0.28f).compositeOver(barra)
        val contPrimario = accent.copy(alpha = 0.32f).compositeOver(fondo)
        return darkColorScheme(
            primary = primary,
            onPrimary = textoSobre(primary),
            primaryContainer = contPrimario,
            onPrimaryContainer = onSurface,
            inversePrimary = accent,
            secondary = primary,
            onSecondary = textoSobre(primary),
            secondaryContainer = seleccion,
            onSecondaryContainer = Color.White,
            tertiary = primary,
            onTertiary = textoSobre(primary),
            tertiaryContainer = contPrimario,
            onTertiaryContainer = onSurface,
            background = fondo,
            onBackground = onSurface,
            surface = fondo,
            onSurface = onSurface,
            surfaceVariant = Color(0xFF26272D),
            onSurfaceVariant = Color(0xFFB4B5BE),
            surfaceTint = primary,
            surfaceDim = barra,
            surfaceBright = Color(0xFF33343B),
            surfaceContainerLowest = Color(0xFF0F1013),
            surfaceContainerLow = barra,
            surfaceContainer = Color(0xFF212227),
            surfaceContainerHigh = Color(0xFF292A30),
            surfaceContainerHighest = Color(0xFF32333A),
            outline = Color(0xFF5A5B64),
            outlineVariant = Color(0xFF34353C),
            error = Color(0xFFFF8A80),
            onError = Color(0xFF3B0A0A),
            errorContainer = Color(0xFF5C1D1D),
            onErrorContainer = Color(0xFFFFDAD6),
        )
    }

    private fun claro(accent: Color): ColorScheme {
        val fondo = Color.White
        val barra = Color(0xFFF3F3F6)
        val onSurface = Color(0xFF1B1B20)
        // Un acento muy claro (amarillo, cian) no se lee sobre blanco: se oscurece.
        val primary = conContraste(accent, fondo, minimo = 4.5, haciaClaro = false)
        val seleccion = accent.copy(alpha = 0.16f).compositeOver(barra)
        val contPrimario = accent.copy(alpha = 0.13f).compositeOver(fondo)
        return lightColorScheme(
            primary = primary,
            onPrimary = textoSobre(primary),
            primaryContainer = contPrimario,
            onPrimaryContainer = onSurface,
            inversePrimary = accent,
            secondary = primary,
            onSecondary = textoSobre(primary),
            secondaryContainer = seleccion,
            onSecondaryContainer = onSurface,
            tertiary = primary,
            onTertiary = textoSobre(primary),
            tertiaryContainer = contPrimario,
            onTertiaryContainer = onSurface,
            background = fondo,
            onBackground = onSurface,
            surface = fondo,
            onSurface = onSurface,
            surfaceVariant = Color(0xFFEDEDF1),
            onSurfaceVariant = Color(0xFF50515A),
            surfaceTint = primary,
            surfaceDim = Color(0xFFE4E4E9),
            surfaceBright = fondo,
            surfaceContainerLowest = fondo,
            surfaceContainerLow = barra,
            surfaceContainer = Color(0xFFEEEEF2),
            surfaceContainerHigh = Color(0xFFE8E8ED),
            surfaceContainerHighest = Color(0xFFE2E2E8),
            outline = Color(0xFF8A8B94),
            outlineVariant = Color(0xFFDCDCE2),
            error = Color(0xFFB3261E),
            onError = Color.White,
            errorContainer = Color(0xFFFCE4E2),
            onErrorContainer = Color(0xFF410E0B),
        )
    }

    /** Blanco o casi negro, el que más contraste tenga sobre [fondo]. */
    fun textoSobre(fondo: Color): Color =
        if (contraste(Color.White, fondo) >= contraste(Color(0xFF111114), fondo)) Color.White else Color(0xFF111114)

    /** Relación de contraste WCAG entre dos colores opacos (1..21). */
    fun contraste(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /**
     * Mezcla [color] hacia blanco (o negro) en pasos hasta llegar al
     * contraste [minimo] contra [fondo]. Conserva el tono del acento.
     */
    fun conContraste(color: Color, fondo: Color, minimo: Double, haciaClaro: Boolean): Color {
        val destino = if (haciaClaro) Color.White else Color.Black
        var c = color.copy(alpha = 1f)
        var paso = 0
        while (contraste(c, fondo) < minimo && paso < 20) {
            paso++
            c = destino.copy(alpha = paso * 0.05f).compositeOver(color.copy(alpha = 1f))
        }
        return c
    }

    private val tipografia = Typography().let { t ->
        t.copy(
            titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
            titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
            bodyLarge = t.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
            bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp),
            labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
            labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
        )
    }

    private val formas = Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )

    @Composable
    fun Tema(dark: Boolean, accentArgb: Int, content: @Composable () -> Unit) {
        val colorScheme = remember(dark, accentArgb) { esquema(dark, accentArgb) }
        MaterialTheme(
            colorScheme = colorScheme,
            typography = tipografia,
            shapes = formas,
            content = content,
        )
    }
}
