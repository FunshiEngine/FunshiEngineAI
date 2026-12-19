package app.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.audio.JdkAudioPlayback
import voice.config.TtsProvider
import voice.error.VoiceException
import voice.session.LectorEnVoz
import voice.sherpa.CatalogoVoces

/**
 * Voces neuronales locales con sherpa-onnx (P5): catálogo, descarga, prueba y
 * ajustes de locución. Son funciones de extensión sobre el ViewModel, como el
 * resto de las áreas.
 */

/** Relee qué voces del catálogo están descargadas y cuál está en uso. */
internal fun ChatViewModel.refreshVocesSherpa() {
    scope.launch(Dispatchers.IO) {
        val estados = runCatching {
            // Sólo cuenta como "en uso" si la locución es, de verdad, sherpa-onnx.
            val enUso = if (config.voice.tts.provider == TtsProvider.SHERPA) config.voice.tts.sherpaVoz else ""
            vocesSherpa.estados(enUso)
        }.getOrDefault(emptyList())
        withContext(Dispatchers.Main) { estadosVozSherpa = estados }
    }
}

/**
 * Descarga (reanudable y verificada) una voz del catálogo. Si ya estaba, no
 * hace nada. La descarga no la activa: eso es "Usar".
 */
internal fun ChatViewModel.descargarVozSherpa(id: String) {
    if (vozSherpaDescargando != null) return
    val voz = CatalogoVoces.porId(id) ?: return
    vozSherpaDescargando = id
    vozSherpaProgreso = 0
    mensajeSherpa = "Descargando ${voz.etiqueta}…"
    scope.launch {
        try {
            withContext(Dispatchers.IO) {
                vocesSherpa.descargar(voz) { pct, msg ->
                    scope.launch(Dispatchers.Main) {
                        vozSherpaProgreso = pct
                        mensajeSherpa = msg
                    }
                }
            }
            mensajeSherpa = "${voz.etiqueta} lista para usar."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mensajeSherpa = "No se pudo descargar ${voz.etiqueta}: ${friendly(e)}"
        } finally {
            vozSherpaDescargando = null
            vozSherpaProgreso = null
            refreshVocesSherpa()
        }
    }
}

/** Activa una voz descargada como motor de locución (y el proveedor SHERPA). */
internal fun ChatViewModel.usarVozSherpa(id: String) {
    val voz = CatalogoVoces.porId(id) ?: return
    config = config.copy(
        voice = config.voice.copy(
            tts = config.voice.tts.copy(
                provider = TtsProvider.SHERPA,
                sherpaVoz = voz.id,
                sherpaHablante = -1,
            ),
        ),
    ).saveLater()
    mensajeSherpa = "Locución: ${voz.etiqueta}."
    refreshVocesSherpa()
}

/** Borra una voz descargada (y una descarga a medias). Si estaba en uso, detiene el modo voz. */
internal fun ChatViewModel.quitarVozSherpa(id: String) {
    val voz = CatalogoVoces.porId(id) ?: return
    if (config.voice.tts.sherpaVoz == id) {
        if (vozModoActivo) stopVoiceMode()
        config = config.copy(
            voice = config.voice.copy(tts = config.voice.tts.copy(sherpaVoz = "")),
        ).saveLater()
    }
    scope.launch(Dispatchers.IO) {
        val borrada = try {
            vocesSherpa.borrar(voz)
            true
        } catch (_: Exception) {
            false
        }
        withContext(Dispatchers.Main) {
            mensajeSherpa = if (borrada) {
                "Voz ${voz.etiqueta} desinstalada."
            } else {
                "No se pudo borrar ${voz.etiqueta}."
            }
            refreshVocesSherpa()
        }
    }
}

/**
 * Prueba una voz: descarga el binario si falta y lee una frase de ejemplo.
 * Se puede probar sin activarla.
 */
internal fun ChatViewModel.probarVozSherpa(id: String) {
    val voz = CatalogoVoces.porId(id) ?: return
    pruebaVozJob?.cancel()
    pruebaVozJob = scope.launch {
        try {
            vozSherpaProbando = id
            if (!withContext(Dispatchers.IO) { vocesSherpa.descargada(voz) }) {
                mensajeSherpa = "Descargando ${voz.etiqueta}…"
                withContext(Dispatchers.IO) {
                    vocesSherpa.descargar(voz) { pct, msg ->
                        scope.launch(Dispatchers.Main) {
                            vozSherpaProgreso = pct
                            mensajeSherpa = msg
                        }
                    }
                }
                refreshVocesSherpa()
            }
            mensajeSherpa = "Preparando sherpa-onnx…"
            sherpa.ensureReady { p ->
                scope.launch(Dispatchers.Main) {
                    mensajeSherpa = p.mensaje + (p.porcentaje?.let { " · $it%" } ?: "")
                }
            }
            val tts = voiceService.sherpaTts(voz.id)
            val frase = "Hola, soy ${voz.etiqueta}. Así suena esta voz en español."
            LectorEnVoz.probar(tts, JdkAudioPlayback(), frase)
            mensajeSherpa = "${voz.etiqueta}: prueba terminada."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mensajeSherpa = "No se pudo probar ${voz.etiqueta}: ${friendly(e)}"
        } finally {
            vozSherpaProbando = null
            vozSherpaProgreso = null
            refreshBinarios()
        }
    }
}

/** Descarga (o actualiza) el binario `sherpa-onnx-offline-tts`. */
internal fun ChatViewModel.installSherpa() {
    scope.launch {
        try {
            mensajeSherpa = "Preparando sherpa-onnx…"
            val path = sherpa.ensureReady { p ->
                mensajeSherpa = p.mensaje + (p.porcentaje?.let { " · $it%" } ?: "")
            }
            mensajeSherpa = "sherpa-onnx listo: ${path.ejecutable}"
        } catch (e: CancellationException) {
            mensajeSherpa = "Descarga cancelada."
        } catch (e: Exception) {
            mensajeSherpa = friendly(e)
        } finally {
            refreshBinarios()
        }
    }
}

/** Busca una versión nueva del binario oficial (se aplica en el próximo uso). */
internal fun ChatViewModel.buscarActualizacionSherpa() = buscarAhora("sherpa-onnx", { mensajeSherpa = it }) {
    if (config.voice.tts.sherpaPath.isNotBlank()) null else sherpa.buscarActualizacion()
}

/* ---------------------------------------------------------------------------
 * Ajustes de locución con sherpa-onnx.
 * ------------------------------------------------------------------------- */

/** Voz de sherpa-onnx elegida. */
internal fun ChatViewModel.setTtsSherpaVoz(id: String) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(sherpaVoz = id, sherpaHablante = -1)),
    ).saveLater()
}

/** Hablante dentro de la voz (-1 = el de por defecto, en español). */
internal fun ChatViewModel.setTtsSherpaHablante(sid: Int) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(sherpaHablante = sid)),
    ).saveLater()
}

/** Hilos de sherpa-onnx (0 = automático). */
internal fun ChatViewModel.setTtsSherpaHilos(n: Int) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(sherpaHilos = n.coerceIn(0, 32))),
    ).saveLater()
}

/** Velocidad de las voces de sherpa-onnx (0.5 - 2.0). */
internal fun ChatViewModel.setTtsSherpaVelocidad(v: Float) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(sherpaVelocidad = v.coerceIn(0.5f, 2.0f))),
    ).saveLater()
}

/** Binario propio de `sherpa-onnx-offline-tts` (vacío = el oficial). */
internal fun ChatViewModel.setTtsSherpaPath(path: String) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(sherpaPath = path.trim())),
    ).saveLater()
}

/* ---------------------------------------------------------------------------
 * Leer una respuesta en voz alta.
 * ------------------------------------------------------------------------- */

/**
 * Lee [texto] con el motor de locución configurado. Pedir otra lectura corta
 * la anterior. El botón de cada respuesta del asistente llama acá.
 */
internal fun ChatViewModel.leerEnVozAlta(texto: String) {
    if (texto.isBlank()) return
    if (leyendoRespuesta) {
        detenerLectura()
        return
    }
    lecturaVozJob?.cancel()
    lecturaVozJob = scope.launch {
        val lector = try {
            val tts = voiceService.textToSpeech()
                ?: throw VoiceException(
                    voice.error.VoiceErrorCode.CONFIG_INVALIDA,
                    "Elegí un motor de locución en Ajustes → Voz.",
                )
            LectorEnVoz(tts, JdkAudioPlayback())
        } catch (e: Exception) {
            voiceError = friendly(e)
            return@launch
        }
        lectorVozActual = lector
        leyendoRespuesta = true
        try {
            lector.leer(textForSpeech(texto))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            voiceError = friendly(e)
        } finally {
            if (lectorVozActual === lector) lectorVozActual = null
            leyendoRespuesta = false
        }
    }
}

/** Corta la lectura en voz alta en curso (también lo que ya está sonando). */
internal fun ChatViewModel.detenerLectura() {
    lectorVozActual?.detener()
    lectorVozActual = null
    lecturaVozJob?.cancel()
    lecturaVozJob = null
    leyendoRespuesta = false
}
