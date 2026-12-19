package app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chat.ChatViewModel
import app.chat.descargarVozSherpa
import app.chat.installSherpa
import app.chat.probarVozSherpa
import app.chat.quitarVozSherpa
import app.chat.refreshBinarios
import app.chat.refreshVocesSherpa
import app.chat.setTtsSherpaPath
import app.chat.usarVozSherpa
import app.chat.buscarActualizacionSherpa
import voice.sherpa.EstadoVoz

/**
 * Catálogo de **voces neuronales locales** (sherpa-onnx, P5).
 *
 * La lista es fija (no hay buscador): las voces publicadas por sherpa-onnx
 * para español. Descargar no cambia nada; "Usar" elige la voz de la locución
 * y "Probar" la lee sin tocar la configuración.
 */
@Composable
internal fun SherpaVocesPane(vm: ChatViewModel) {
    val cfg = vm.config.voice
    LaunchedEffect(Unit) {
        vm.refreshVocesSherpa()
        vm.refreshBinarios()
    }

    Text("Voces neuronales (sherpa-onnx)", style = MaterialTheme.typography.titleMedium)
    Text(
        "Leen las respuestas en voz alta en el equipo, sin internet. Se descargan una vez; " +
            "la app baja también el binario oficial de sherpa-onnx. Para elegir la voz de la " +
            "locución: Ajustes → Voz.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (vm.mensajeSherpa.isNotBlank()) {
        Text(vm.mensajeSherpa, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
    }
    if (vm.vozSherpaDescargando != null) {
        val p = vm.vozSherpaProgreso
        Spacer(Modifier.height(6.dp))
        if (p != null) {
            LinearProgressIndicator(progress = { p.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }

    Spacer(Modifier.height(4.dp))
    vm.estadosVozSherpa.forEach { estado -> VozSherpaCard(vm, estado) }

    Spacer(Modifier.height(8.dp))
    BinarioCard(
        titulo = "sherpa-onnx (motor de locución)",
        estado = vm.binarioSherpa,
        variante = "cpu",
        propio = cfg.tts.sherpaPath.trim().ifBlank { null },
        onVariante = {},
    ) {
        OutlinedButton(onClick = { vm.installSherpa() }) {
            Text("Descargar sherpa-onnx", fontSize = 12.sp)
        }
        OutlinedButton(
            onClick = { vm.buscarActualizacionSherpa() },
            enabled = !vm.buscandoBinario && cfg.tts.sherpaPath.isBlank(),
        ) { Text("Buscar actualización", fontSize = 12.sp) }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = cfg.tts.sherpaPath,
            onValueChange = { vm.setTtsSherpaPath(it) },
            label = { Text("Binario propio (vacío = el oficial que descarga la app)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Tarjeta de una voz del catálogo: estado + probar/descargar/usar/quitar. */
@Composable
private fun VozSherpaCard(vm: ChatViewModel, estado: EstadoVoz) {
    val voz = estado.voz
    val descargando = vm.vozSherpaDescargando == voz.id
    val probando = vm.vozSherpaProbando == voz.id
    var confirmarDesinstalar by remember(voz.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(voz.etiqueta, style = MaterialTheme.typography.titleSmall)
            Text(
                "${voz.descripcion} · ${voz.calidad} · ~${voz.sizeMb} MB",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    estado.enUso -> "En uso"
                    estado.descargada -> "Descargada"
                    descargando -> "Descargando…"
                    else -> "No descargada"
                },
                fontSize = 12.sp,
                color = if (estado.enUso) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (descargando) {
                val p = vm.vozSherpaProgreso
                Spacer(Modifier.height(6.dp))
                if (p != null) {
                    LinearProgressIndicator(progress = { p.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text("$p%", fontSize = 11.sp)
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!estado.descargada && !estado.enUso) {
                    Button(
                        onClick = { vm.descargarVozSherpa(voz.id) },
                        enabled = vm.vozSherpaDescargando == null,
                    ) { Text("Descargar", fontSize = 12.sp) }
                }
                if (estado.descargada && !estado.enUso) {
                    Button(onClick = { vm.usarVozSherpa(voz.id) }) { Text("Usar", fontSize = 12.sp) }
                }
                OutlinedButton(
                    onClick = { vm.probarVozSherpa(voz.id) },
                    enabled = vm.vozSherpaProbando == null && vm.vozSherpaDescargando == null,
                ) { Text(if (probando) "Probando…" else "Probar", fontSize = 12.sp) }
                if (estado.descargada) {
                    OutlinedButton(
                        onClick = { confirmarDesinstalar = true },
                        enabled = !descargando && !probando,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Desinstalar", fontSize = 12.sp)
                    }
                }
            }
        }
    }
    if (confirmarDesinstalar) {
        AlertDialog(
            onDismissRequest = { confirmarDesinstalar = false },
            title = { Text("Desinstalar ${voz.etiqueta}") },
            text = {
                Text(
                    if (estado.enUso) {
                        "Esta voz está actualmente en uso (~${voz.sizeMb} MB). Se detendrá el modo voz si está activo y se borrarán sus archivos del disco."
                    } else {
                        "Se borrarán los archivos de la voz (~${voz.sizeMb} MB) del disco."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmarDesinstalar = false
                        vm.quitarVozSherpa(voz.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Desinstalar") }
            },
            dismissButton = {
                TextButton(onClick = { confirmarDesinstalar = false }) { Text("Cancelar") }
            },
        )
    }
}
