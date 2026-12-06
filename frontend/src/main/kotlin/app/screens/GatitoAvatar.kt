package app.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import app.core.GatitoAnimo
import app.core.VozFase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Gatito kawaii dibujado con Canvas (P7): sin imágenes, sin librerías.
 *
 * Respira, parpadea, mueve la cola y reacciona al audio: las orejas vibran con
 * el micrófono y la boca se abre con el nivel real de la voz (o con una
 * envolvente procedural si la salida no expone amplitud). El ánimo cambia
 * ojos, mejillas y boca.
 */
@Composable
fun GatitoAvatar(
    fase: VozFase,
    animo: GatitoAnimo,
    nivel: Float,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var ojosCerrados by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(Random.nextLong(2600L, 5400L))
            ojosCerrados = true
            kotlinx.coroutines.delay(110)
            ojosCerrados = false
        }
    }
    val transicion = rememberInfiniteTransition(label = "gatito")
    val respiracion by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "respiracion",
    )
    val cola by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "cola",
    )
    val brillo by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "brillo",
    )
    val claro = cs.surface.luminance() > 0.5f
    val pelaje = if (claro) Color(0xFFFFF6E8) else Color(0xFFF3E7D3)
    val sombra = Color(0x2E5B3A18)
    val contorno = Color(0xFF7D6047)
    val rosa = Color(0xFFFFB3C1)
    val tinte = when (animo) {
        GatitoAnimo.FELIZ -> Color(0xFFD9A21B)
        GatitoAnimo.CURIOSA -> Color(0xFF3E9C8A)
        GatitoAnimo.PENSATIVA -> Color(0xFFD99A2B)
        GatitoAnimo.TRISTE -> Color(0xFF7B93AD)
        GatitoAnimo.NEUTRA -> cs.primary
    }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.56f
        // La respiración es sutil: escala el radio y no todo el lienzo.
        val r = min(w, h) * 0.27f * (1f + 0.012f * sin(respiracion * 2f * PI.toFloat()))

        // Anillos de escucha: laten con el nivel del micrófono.
        if (fase == VozFase.ESCUCHANDO || fase == VozFase.INACTIVA) {
            val pulso = 0.5f + 0.5f * sin(respiracion * 2f * PI.toFloat())
            for (i in 0..1) {
                val radio = r * (1.22f + 0.16f * i + 0.10f * pulso)
                drawCircle(
                    color = tinte.copy(alpha = 0.16f - 0.05f * i),
                    radius = radio,
                    center = Offset(cx, cy),
                    style = Stroke(width = r * 0.03f),
                )
            }
        }

        // Sombra suave bajo la cara.
        drawOval(
            color = sombra,
            topLeft = Offset(cx - r * 0.95f, cy + r * 0.82f),
            size = Size(r * 1.9f, r * 0.34f),
        )

        // Cola detrás de la cabeza, con vaivén.
        val vaiven = sin(cola * 2f * PI.toFloat()) * r * 0.16f
        val colaPath = Path().apply {
            moveTo(cx + r * 0.72f, cy + r * 0.55f)
            quadraticBezierTo(
                cx + r * 1.35f,
                cy + r * 0.45f + vaiven,
                cx + r * 1.22f,
                cy - r * 0.18f + vaiven * 1.4f,
            )
        }
        drawPath(colaPath, contorno, style = Stroke(width = r * 0.17f, cap = StrokeCap.Round))
        drawPath(colaPath, pelaje, style = Stroke(width = r * 0.12f, cap = StrokeCap.Round))

        // Orejas: se erguían al escuchar y caen con error o tristeza.
        val (perkIzq, perkDer) = when {
            fase == VozFase.ERROR || animo == GatitoAnimo.TRISTE -> -0.10f to -0.10f
            animo == GatitoAnimo.PENSATIVA -> 0.02f to -0.08f
            fase == VozFase.ESCUCHANDO -> 0.06f to 0.06f
            else -> 0f to 0f
        }
        val vibrar = if (fase == VozFase.ESCUCHANDO) nivel * r * 0.05f else 0f
        oreja(cx - r * 0.56f - vibrar, cy - r * 0.72f, r * 0.42f, r * 1.18f + perkIzq * r, -0.30f, pelaje, rosa, contorno)
        oreja(cx + r * 0.56f + vibrar, cy - r * 0.72f, r * 0.42f, r * 1.18f + perkDer * r, 0.30f, pelaje, rosa, contorno)

        // Cabeza.
        drawCircle(pelaje, radius = r, center = Offset(cx, cy))
        drawCircle(contorno, radius = r, center = Offset(cx, cy), style = Stroke(width = r * 0.028f))

        // Mejillas.
        val mejilla = tinte.copy(alpha = if (animo == GatitoAnimo.FELIZ) 0.55f else 0.32f)
        drawOval(mejilla, Offset(cx - r * 0.74f, cy + r * 0.18f), Size(r * 0.30f, r * 0.18f))
        drawOval(mejilla, Offset(cx + r * 0.44f, cy + r * 0.18f), Size(r * 0.30f, r * 0.18f))

        // Ojos.
        val arriba = fase == VozFase.PENSANDO || animo == GatitoAnimo.PENSATIVA
        val mirarArriba = if (arriba) -r * 0.05f else 0f
        val mirarLado = if (animo == GatitoAnimo.CURIOSA) (cola - 0.5f) * r * 0.06f else 0f
        val ojoAlto = if (arriba) r * 0.22f else r * 0.25f
        ojo(cx - r * 0.36f, cy - r * 0.06f, r, animo, ojosCerrados, mirarLado, mirarArriba, ojoAlto, contorno)
        ojo(cx + r * 0.36f, cy - r * 0.06f, r, animo, ojosCerrados, mirarLado, mirarArriba, ojoAlto, contorno)

        // Cejas tristes.
        if (animo == GatitoAnimo.TRISTE) {
            drawLine(
                contorno.copy(alpha = 0.7f),
                Offset(cx - r * 0.50f, cy - r * 0.34f),
                Offset(cx - r * 0.24f, cy - r * 0.40f),
                strokeWidth = r * 0.03f,
                cap = StrokeCap.Round,
            )
            drawLine(
                contorno.copy(alpha = 0.7f),
                Offset(cx + r * 0.50f, cy - r * 0.34f),
                Offset(cx + r * 0.24f, cy - r * 0.40f),
                strokeWidth = r * 0.03f,
                cap = StrokeCap.Round,
            )
        }

        // Nariz y boca.
        val nariz = Path().apply {
            moveTo(cx, cy + r * 0.30f)
            lineTo(cx - r * 0.055f, cy + r * 0.22f)
            lineTo(cx + r * 0.055f, cy + r * 0.22f)
            close()
        }
        drawPath(nariz, rosa)

        val hablando = fase == VozFase.HABLANDO
        if (hablando) {
            // Envolvente: el nivel real manda; si no hay fuente, una ondulación.
            val env = if (nivel > 0.01f) nivel else 0.30f + 0.25f * abs(sin(brillo * 2f * PI.toFloat()))
            val alto = r * (0.08f + 0.30f * env)
            val ancho = r * (0.34f + 0.08f * env)
            drawOval(
                color = Color(0xFF6E3B44),
                topLeft = Offset(cx - ancho / 2f, cy + r * 0.34f),
                size = Size(ancho, alto),
            )
            drawOval(
                color = rosa.copy(alpha = 0.8f),
                topLeft = Offset(cx - ancho * 0.30f, cy + r * 0.34f + alto * 0.55f),
                size = Size(ancho * 0.60f, alto * 0.35f),
            )
        } else {
            boca(cx, cy + r * 0.34f, r, animo, contorno)
        }

        // Bigotes.
        val bigote = contorno.copy(alpha = 0.55f)
        for (i in -1..1) {
            val dy = i * r * 0.10f
            drawLine(
                bigote,
                Offset(cx - r * 0.62f, cy + r * 0.28f + dy),
                Offset(cx - r * 1.00f, cy + r * 0.22f + dy * 1.6f),
                strokeWidth = r * 0.018f,
                cap = StrokeCap.Round,
            )
            drawLine(
                bigote,
                Offset(cx + r * 0.62f, cy + r * 0.28f + dy),
                Offset(cx + r * 1.00f, cy + r * 0.22f + dy * 1.6f),
                strokeWidth = r * 0.018f,
                cap = StrokeCap.Round,
            )
        }

        // Puntos suspensivos al pensar.
        if (fase == VozFase.PENSANDO) {
            for (i in 0..2) {
                val fasePunto = (brillo + i * 0.25f) % 1f
                val alpha = 0.25f + 0.75f * (1f - fasePunto)
                drawCircle(
                    contorno.copy(alpha = alpha),
                    radius = r * 0.07f,
                    center = Offset(cx + r * (0.55f + 0.20f * i), cy - r * 1.12f - r * 0.10f * (1f - fasePunto)),
                )
            }
        }
    }
}

private fun DrawScope.oreja(
    baseX: Float,
    baseY: Float,
    ancho: Float,
    alto: Float,
    lado: Float,
    pelaje: Color,
    rosa: Color,
    contorno: Color,
) {
    val inclina = baseX + ancho * lado
    val punta = Offset(inclina + ancho * lado, baseY - alto)
    val oreja = Path().apply {
        moveTo(baseX - ancho * 0.45f, baseY)
        lineTo(punta.x, punta.y)
        lineTo(baseX + ancho * 0.70f, baseY - alto * 0.55f)
        close()
    }
    drawPath(oreja, pelaje)
    drawPath(oreja, contorno, style = Stroke(width = ancho * 0.06f))
    val interna = Path().apply {
        moveTo(baseX - ancho * 0.18f, baseY - alto * 0.10f)
        lineTo(punta.x - ancho * lado * 0.10f, punta.y + alto * 0.14f)
        lineTo(baseX + ancho * 0.44f, baseY - alto * 0.42f)
        close()
    }
    drawPath(interna, rosa.copy(alpha = 0.85f))
}

private fun DrawScope.ojo(
    x: Float,
    y: Float,
    r: Float,
    animo: GatitoAnimo,
    cerrado: Boolean,
    desvioX: Float,
    desvioY: Float,
    alto: Float,
    contorno: Color,
) {
    val ojoColor = Color(0xFF4A3428)
    if (cerrado) {
        drawArc(
            ojoColor,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(x - r * 0.13f, y - r * 0.04f),
            size = Size(r * 0.26f, r * 0.10f),
            style = Stroke(width = r * 0.035f, cap = StrokeCap.Round),
        )
        return
    }
    when (animo) {
        GatitoAnimo.FELIZ -> {
            // Ojos en arco hacia arriba: sonrisa de gato.
            drawArc(
                ojoColor,
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(x - r * 0.14f, y - r * 0.02f),
                size = Size(r * 0.28f, r * 0.18f),
                style = Stroke(width = r * 0.045f, cap = StrokeCap.Round),
            )
        }
        GatitoAnimo.TRISTE -> {
            drawOval(ojoColor, Offset(x - r * 0.10f, y - r * 0.10f), Size(r * 0.20f, r * 0.22f))
            drawCircle(Color.White.copy(alpha = 0.9f), r * 0.035f, Offset(x + r * 0.03f, y - r * 0.04f))
            drawLine(
                contorno.copy(alpha = 0.8f),
                Offset(x - r * 0.14f, y - r * 0.13f),
                Offset(x + r * 0.14f, y - r * 0.16f),
                strokeWidth = r * 0.03f,
                cap = StrokeCap.Round,
            )
        }
        else -> {
            drawOval(ojoColor, Offset(x - r * 0.10f, y - alto / 2f), Size(r * 0.20f, alto))
            drawCircle(
                Color.White.copy(alpha = 0.92f),
                r * 0.045f,
                Offset(x + r * 0.035f + desvioX, y - alto * 0.22f + desvioY),
            )
            if (animo == GatitoAnimo.PENSATIVA) {
                drawLine(
                    contorno.copy(alpha = 0.7f),
                    Offset(x - r * 0.13f, y - alto * 0.62f),
                    Offset(x + r * 0.13f, y - alto * 0.58f),
                    strokeWidth = r * 0.025f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun DrawScope.boca(cx: Float, y: Float, r: Float, animo: GatitoAnimo, contorno: Color) {
    val color = contorno.copy(alpha = 0.9f)
    when (animo) {
        GatitoAnimo.TRISTE -> drawArc(
            color,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.13f, y),
            size = Size(r * 0.26f, r * 0.12f),
            style = Stroke(width = r * 0.028f, cap = StrokeCap.Round),
        )
        GatitoAnimo.FELIZ -> {
            // Boca abierta en sonrisa.
            drawOval(Color(0xFF6E3B44), Offset(cx - r * 0.12f, y - r * 0.02f), Size(r * 0.24f, r * 0.16f))
            drawOval(Color(0xFFFFB3C1), Offset(cx - r * 0.06f, y + r * 0.08f), Size(r * 0.12f, r * 0.045f))
        }
        else -> {
            // Boquita en "w" suave.
            val path = Path().apply {
                moveTo(cx - r * 0.12f, y)
                quadraticBezierTo(cx - r * 0.06f, y + r * 0.09f, cx, y + r * 0.02f)
                quadraticBezierTo(cx + r * 0.06f, y + r * 0.09f, cx + r * 0.12f, y)
            }
            drawPath(path, color, style = Stroke(width = r * 0.026f, cap = StrokeCap.Round))
        }
    }
}
