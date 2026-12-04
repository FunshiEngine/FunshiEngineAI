package app.theme

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/**
 * El tema tiene que leerse con **cualquier** acento que elija el usuario, en
 * claro y en oscuro: el bug que motivó P3 era el ítem seleccionado violeta
 * sobre violeta. Se comprueba el contraste WCAG de los pares que usa la UI.
 */
class ThemeTest {

    companion object {
        private val acentos = listOf(
            0xFF6200EE, // violeta por defecto (muy oscuro)
            0xFFFFEB3B, // amarillo (muy claro)
            0xFF00BCD4, // cian
            0xFF4CAF50, // verde
            0xFFF44336, // rojo
            0xFF000000, // negro
            0xFFFFFFFF, // blanco
            0xFF8AB4F8, // azul claro
        )

        @JvmStatic
        fun casos(): List<Arguments> =
            acentos.flatMap { a -> listOf(true, false).map { Arguments.of(it, a.toInt()) } }
    }

    private fun ok(nombre: String, texto: Color, fondo: Color, minimo: Double) {
        val c = AppTheme.contraste(texto, fondo)
        assertTrue(c >= minimo, "$nombre: contraste %.2f < %.1f".format(c, minimo))
    }

    @ParameterizedTest
    @MethodSource("casos")
    fun `los pares de texto y fondo se leen con cualquier acento`(dark: Boolean, accent: Int) {
        val s = AppTheme.esquema(dark, accent)
        ok("texto normal", s.onSurface, s.surface, 7.0)
        ok("texto en la barra lateral", s.onSurface, s.surfaceContainerLow, 7.0)
        ok("texto secundario", s.onSurfaceVariant, s.surface, 4.5)
        ok("texto secundario en la barra", s.onSurfaceVariant, s.surfaceContainerLow, 4.5)
        ok("ítem seleccionado", s.onSecondaryContainer, s.secondaryContainer, 4.5)
        ok("burbuja del usuario", s.onPrimaryContainer, s.primaryContainer, 4.5)
        ok("botón principal", s.onPrimary, s.primary, 4.5)
        ok("acento como texto", s.primary, s.surface, 4.5)
        ok("error", s.onErrorContainer, s.errorContainer, 4.5)
    }
}
