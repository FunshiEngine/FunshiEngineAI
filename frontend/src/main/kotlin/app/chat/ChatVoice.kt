package app.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicReference
import app.core.GatitoAnimo
import app.core.VozFase
import voice.api.TtsOptions
import voice.audio.JdkAudioPlayback
import voice.audio.JdkMicrophoneCapture
import voice.config.SttProvider
import voice.config.TtsProvider
import voice.error.VoiceException
import voice.session.LectorEnVoz
import voice.session.VoiceSession

/**
 * Voz en el chat (V1): **dictado por voz** y **chat por voz**.
 *
 * Son dos funciones sobre la misma machinery:
 *
 *  - **Dictado**: se pulsa el micrófono, se habla, y el texto transcrito
 *    aparece en el redactor. No se envía solo: el usuario lo revisa y lo
 *    manda como cualquier otro mensaje.
 *  - **Chat por voz**: el bucle `escuchar → enviar → responder → hablar`.
 *    El texto transcrito entra por [ChatViewModel.send], o sea por **el mismo
 *    camino que el chat de texto**: RAG, herramientas, permisos, citas y
 *    persistencia funcionan igual. La respuesta se lee en voz alta.
 *
 * Son funciones de extensión sobre el ViewModel (mismo patrón que el resto de
 * áreas): el ViewModel sigue siendo el dueño del estado.
 */

/**
 * Compone la sesión de voz con los motores de la configuración.
 *
 * Devuelve `null` (y deja el motivo en [ChatViewModel.voiceError]) si no hay
 * motor de dictado o si la configuración está incompleta: mejor un mensaje
 * claro que un micrófono que no transcribe nada.
 */
internal fun ChatViewModel.buildVoiceSession(
    requiereLocucion: Boolean = false,
    ajustes: voice.config.CaptureConfig? = null,
): VoiceSession? {
    val cfg = config.resolvedVoice(llmService.credentials)
    if (!cfg.enabled) {
        voiceError = "La voz está apagada. Activala en Ajustes → Voz."
        return null
    }
    val problemas = cfg.validate()
    if (problemas.isNotEmpty()) {
        voiceError = problemas.joinToString(" ")
        return null
    }
    val stt = try {
        voiceService.speechToText()
    } catch (e: VoiceException) {
        voiceError = e.message
        return null
    }
    if (stt == null) {
        voiceError = "No hay motor de dictado configurado. Elegilo en Ajustes → Voz."
        return null
    }
    val tts = try {
        voiceService.textToSpeech()
    } catch (e: VoiceException) {
        if (requiereLocucion) {
            voiceError = e.message
            return null
        }
        null // Sin locución el chat por voz igual funciona (responde por texto).
    }
    if (requiereLocucion && tts == null) {
        voiceError = "El modo voz necesita locución: elegí una voz en Modelos → Voces o un motor en Ajustes → Voz."
        return null
    }
    return VoiceSession(
        capture = JdkMicrophoneCapture(),
        stt = stt,
        playback = JdkAudioPlayback(),
        tts = tts,
        settings = ajustes ?: cfg.capture,
    )
}

/**
 * Dictado: empieza a escuchar o, si ya está escuchando, corta.
 *
 * El texto transcrito **se deja en el redactor**: el usuario lo revisa y lo
 * envía cuando quiere (dictar y enviar sin querer sería una sorpresa).
 */
internal fun ChatViewModel.toggleDictation() {
    if (voiceListening) {
        stopDictation()
        return
    }
    if (voiceActive) {
        voiceError = "El chat por voz está activo: termínalo antes de dictar."
        return
    }
    if (vozModoActivo) {
        voiceError = "El modo voz está activo: salí de él antes de dictar."
        return
    }
    val session = buildVoiceSession() ?: return
    voiceError = ""
    voiceTranscript = ""
    voiceJob = scope.launch {
        try {
            voiceListening = true
            when (val result = session.listen()) {
                is VoiceSession.ListenResult.Text -> {
                    voiceTranscript = result.text
                    val actual = composerInput.trim()
                    composerInput = if (actual.isEmpty()) result.text else "$actual ${result.text}"
                }
                is VoiceSession.ListenResult.Silence -> voiceError = "No se oyó nada."
                is VoiceSession.ListenResult.Failed -> voiceError = result.error.message
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            voiceError = friendly(e)
        } finally {
            voiceListening = false
            session.stop()
        }
    }
}

/** Corta el dictado en curso. */
internal fun ChatViewModel.stopDictation() {
    voiceJob?.cancel()
    voiceJob = null
    voiceListening = false
}

/**
 * Chat por voz: arranca el bucle `escuchar → responder → hablar`.
 *
 * El micrófono se abre y se cierra en cada turno, y **nunca** está abierto
 * mientras se reproduce la respuesta: así el micrófono no escucha la voz del
 * modelo (el clásico problema de la realimentación).
 */
internal fun ChatViewModel.startVoiceChat() {
    if (voiceActive || vozModoActivo) return
    val session = buildVoiceSession() ?: return
    voiceError = ""
    voiceActive = true
    voiceJob = scope.launch {
        try {
            while (voiceActive && isActive) {
                voiceListening = true
                voiceStatus = "Escuchando…"
                val listened = session.listen()
                voiceListening = false
                val text = when (listened) {
                    is VoiceSession.ListenResult.Text -> listened.text
                    is VoiceSession.ListenResult.Silence -> continue
                    is VoiceSession.ListenResult.Failed -> {
                        voiceError = listened.error.message
                        voiceStatus = ""
                        break
                    }
                }
                voiceTranscript = text
                voiceStatus = "Pensando…"
                val answer = askAndWaitForAnswer(text)
                if (answer.isBlank()) continue
                if (config.voice.speakAnswers) {
                    voiceSpeaking = true
                    voiceStatus = "Hablando…"
                    try {
                        session.speak(textForSpeech(answer))
                    } finally {
                        voiceSpeaking = false
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            voiceError = friendly(e)
        } finally {
            voiceActive = false
            voiceListening = false
            voiceSpeaking = false
            voiceStatus = ""
            session.stop()
        }
    }
}

/** Corta el chat por voz. */
internal fun ChatViewModel.stopVoiceChat() {
    voiceActive = false
    voiceJob?.cancel()
    voiceJob = null
    voiceListening = false
    voiceSpeaking = false
    voiceStatus = ""
    voiceAnswer?.let { pending ->
        voiceAnswer = null
        pending.deferred.complete("")
    }
}

/* ---------------------------------------------------------------------------
 * Modo voz (P7): pantalla dedicada, sin chat visible.
 * ------------------------------------------------------------------------- */

/**
 * Prepara el modo voz **sin abrir el micrófono**: valida los motores, crea el
 * lector y deja la fase en LISTO.
 *
 * La conversación (y con ella el micrófono) arranca recién con
 * [comenzarConversacion], cuando el usuario lo pide.
 */
internal fun ChatViewModel.startVoiceMode() {
    if (vozModoActivo) return
    if (voiceActive) stopVoiceChat()
    // Endpointing corto sólo en este modo: al callarse, se responde enseguida.
    val ajustes = ajustesModoVoz(config.voice.capture)
    val session = buildVoiceSession(requiereLocucion = true, ajustes = ajustes)
    if (session == null) {
        vozFase = VozFase.ERROR
        return
    }
    val tts = try {
        voiceService.textToSpeech()
    } catch (_: VoiceException) {
        null
    }
    if (tts == null) {
        voiceError = "El modo voz necesita locución: elegí una voz en Modelos → Voces."
        vozFase = VozFase.ERROR
        session.stop()
        return
    }
    voiceError = ""
    vozModoActivo = true
    vozFase = VozFase.LISTO
    vozAnimo = GatitoAnimo.NEUTRA
    // El primer ánimo del turno puede entrar enseguida.
    vozAnimoDesdeMs = 0L
    vozNivel = 0f
    vozSubtituloUsuario = ""
    vozSubtituloGatito = ""
    vozLatenciaMs = null
    vozSesion = session
    vozTts = tts
    vozLector = LectorEnVoz(tts, JdkAudioPlayback())
}

/**
 * Arranca el bucle `escuchar → pensar → hablar` (LISTO → conversación).
 *
 * Se llama sólo cuando el usuario pulsa Comenzar; ahí se abre el micrófono.
 * La conversación pasa por el mismo `send()` que el chat de texto (RAG,
 * herramientas, permisos y persistencia incluidos); la locución es
 * obligatoria: sin voz no hay modo voz.
 */
internal fun ChatViewModel.comenzarConversacion() {
    if (!vozModoActivo || voiceJob != null) return
    val session = vozSesion ?: return
    val tts = vozTts ?: return
    val lector = vozLector ?: return
    vozFase = VozFase.ESCUCHANDO
    vozNivelJob = scope.launch {
        while (isActive && vozModoActivo) {
            val crudo = when (vozFase) {
                VozFase.ESCUCHANDO -> session.nivel()
                VozFase.HABLANDO -> lector.nivel()
                else -> -1f
            }
            if (crudo >= 0f) {
                val objetivo = (crudo * NIVEL_AMPLIFICACION).coerceIn(0f, 1f)
                vozNivel = vozNivel * 0.65f + objetivo * 0.35f
            } else {
                vozNivel *= 0.8f
            }
            delay(NIVEL_POLL_MS)
        }
    }
    voiceJob = scope.launch {
        try {
            while (vozModoActivo && isActive) {
                vozFase = VozFase.ESCUCHANDO
                aplicarAnimo(animoDe(VozFase.ESCUCHANDO, "", ""))
                vozSubtituloGatito = ""
                vozNivel = 0f
                voiceListening = true
                val listened = session.listen()
                voiceListening = false
                // Desde acá se mide el presupuesto de latencia del turno.
                val finEscucha = System.nanoTime()
                val text = when (listened) {
                    is VoiceSession.ListenResult.Text -> listened.text
                    is VoiceSession.ListenResult.Silence -> continue
                    is VoiceSession.ListenResult.Failed -> {
                        voiceError = listened.error.message
                        vozFase = VozFase.ERROR
                        break
                    }
                }
                vozSubtituloUsuario = text
                voiceTranscript = text
                vozFase = VozFase.PENSANDO
                aplicarAnimo(animoDe(VozFase.PENSANDO, text, ""))

                // Locución incremental por frases: apenas llega la primera frase
                // completa del streaming del modelo se empieza a hablar, sin
                // muletillas robóticas ni esperas hasta el final de la respuesta.
                val canalFrases = kotlinx.coroutines.channels.Channel<String>(
                    kotlinx.coroutines.channels.Channel.UNLIMITED,
                )
                var habloPorStream = false
                val lectura = launch {
                    lector.leerFlujo(canalFrases) { indice, frase ->
                        habloPorStream = true
                        if (indice == 0) {
                            vozLatenciaMs = (System.nanoTime() - finEscucha) / 1_000_000
                            vozFase = VozFase.HABLANDO
                            voiceSpeaking = true
                            aplicarAnimo(animoDe(VozFase.HABLANDO, text, frase))
                        }
                        vozSubtituloGatito = frase
                    }
                }
                vozLecturaJob = lectura
                val answer = try {
                    askAndWaitForAnswer(text, canalFrases)
                } finally {
                    canalFrases.close()
                }
                try {
                    lectura.join()
                    // Si el motor devolvió respuesta sin streaming de deltas, se lee completa.
                    if (!habloPorStream && answer.isNotBlank() && vozModoActivo && vozFase != VozFase.ESCUCHANDO) {
                        vozFase = VozFase.HABLANDO
                        aplicarAnimo(animoDe(VozFase.HABLANDO, text, answer))
                        voiceSpeaking = true
                        val lecturaCompleta = launch {
                            lector.leer(textForSpeech(answer)) { indice, _, frase ->
                                if (indice == 0) {
                                    vozLatenciaMs = (System.nanoTime() - finEscucha) / 1_000_000
                                }
                                vozSubtituloGatito = frase
                            }
                        }
                        vozLecturaJob = lecturaCompleta
                        lecturaCompleta.join()
                    }
                } finally {
                    if (vozLecturaJob === lectura) vozLecturaJob = null
                    voiceSpeaking = false
                }
                vozSubtituloGatito = ""
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            voiceError = friendly(e)
            vozFase = VozFase.ERROR
            aplicarAnimo(GatitoAnimo.TRISTE, forzar = true)
        } finally {
            vozNivelJob?.cancel()
            vozNivelJob = null
            voiceListening = false
            voiceSpeaking = false
            vozNivel = 0f
            vozSubtituloGatito = ""
            if (vozLector === lector) vozLector = null
            lector.detener()
            session.stop()
            if (vozFase != VozFase.ERROR) vozFase = VozFase.INACTIVA
        }
    }
}

/** Cierra el modo voz y libera micrófono y altavoz. */
internal fun ChatViewModel.stopVoiceMode() {
    vozModoActivo = false
    vozNivelJob?.cancel()
    vozNivelJob = null
    vozLecturaJob?.cancel()
    vozLecturaJob = null
    vozLector?.detener()
    vozLector = null
    vozSesion?.stop()
    vozSesion = null
    vozTts = null
    voiceJob?.cancel()
    voiceJob = null
    voiceListening = false
    voiceSpeaking = false
    vozNivel = 0f
    vozSubtituloGatito = ""
    vozLatenciaMs = null
    vozFase = VozFase.INACTIVA
    aplicarAnimo(GatitoAnimo.NEUTRA, forzar = true)
    voiceAnswer?.let { pending ->
        voiceAnswer = null
        pending.canalFrases?.close()
        pending.deferred.complete("")
    }
}

/**
 * Interrumpe el turno (razonamiento en curso o locución) y vuelve a escuchar
 * **sin salir** del modo. Al interrumpir durante PENSANDO o mientras el modelo
 * sigue generando, cancela también la generación activa del LLM.
 */
internal fun ChatViewModel.interrumpirVoz() {
    when (vozFase) {
        VozFase.PENSANDO -> {
            vozLector?.detener()
            vozLecturaJob?.cancel()
            vozLecturaJob = null
            if (busy) cancel()
            voiceAnswer?.let { pending ->
                voiceAnswer = null
                pending.canalFrases?.close()
                pending.deferred.complete("")
            }
        }
        VozFase.HABLANDO -> {
            vozLector?.detener()
            vozLecturaJob?.cancel()
            vozLecturaJob = null
            if (busy) cancel()
        }
        else -> return
    }
    voiceSpeaking = false
    vozNivel = 0f
    vozSubtituloGatito = ""
    vozFase = VozFase.ESCUCHANDO
}

/** Reintenta el bucle tras un error (sin desmontar la pantalla). */
internal fun ChatViewModel.reintentarModoVoz() {
    if (vozModoActivo) stopVoiceMode()
    voiceError = ""
    startVoiceMode()
}

/** Aplica un ánimo respetando la histéresis (salvo [forzar]). */
private fun ChatViewModel.aplicarAnimo(nuevo: GatitoAnimo, forzar: Boolean = false) {
    val ahora = System.currentTimeMillis()
    val aplicado = if (forzar) {
        nuevo
    } else {
        animoConHisteresis(vozAnimo, nuevo, vozAnimoDesdeMs, ahora)
    }
    if (aplicado != vozAnimo) {
        vozAnimo = aplicado
        vozAnimoDesdeMs = ahora
    }
}

/**
 * Ajustes de captura del modo voz: endpointing más corto que el dictado.
 * El resto (tasa, umbral) se respeta tal cual lo configuró el usuario.
 */
internal fun ajustesModoVoz(base: voice.config.CaptureConfig): voice.config.CaptureConfig =
    base.copy(
        silenceTimeoutMs = MODO_SILENCIO_MS,
        minRecordingMs = MODO_VOZ_MINIMA_MS,
        maxRecordingMs = MODO_TOPE_MS,
    )

/** Silencio que cierra la frase en el modo voz (ms). */
private const val MODO_SILENCIO_MS = 1_100L

/** Voz mínima para dar la frase por válida en el modo voz (ms). */
private const val MODO_VOZ_MINIMA_MS = 350L

/** Tope de un turno de voz en el modo voz (ms). */
private const val MODO_TOPE_MS = 20_000L

/** Sondeo del nivel de audio para el avatar (ms). */
private const val NIVEL_POLL_MS = 33L

/** El RMS de voz normal ronda 0.02-0.2: se amplifica para el avatar. */
private const val NIVEL_AMPLIFICACION = 6f

/**
 * Respuesta que el chat por voz está esperando.
 *
 * Lleva la **pregunta** que la voz mandó: así el ViewModel puede distinguir
 * la respuesta esperada de la de otro mensaje (si el usuario escribe mientras
 * la voz espera), y un canal opcional para emitir frases en streaming.
 */
internal class VoiceAwait(
    val question: String,
    val deferred: CompletableDeferred<String>,
    val canalFrases: kotlinx.coroutines.channels.Channel<String>? = null,
)

/**
 * Manda el texto al chat y espera la respuesta.
 *
 * Es el **único** punto donde la voz toca el chat: usa [ChatViewModel.send]
 * (el mismo camino que el usuario) y espera la respuesta por el enganche
 * `voiceAnswer`.
 */
private suspend fun ChatViewModel.askAndWaitForAnswer(
    text: String,
    canalFrases: kotlinx.coroutines.channels.Channel<String>? = null,
): String {
    // No puede haber una respuesta en vuelo: si la hay, se espera a que
    // termine (si no, la respuesta que se espera sería de otro turno).
    while (busy) delay(BUSY_POLL_MS)
    val pending = CompletableDeferred<String>()
    val await = VoiceAwait(text, pending, canalFrases)
    voiceAnswer = await
    send(text)
    return try {
        withTimeout(ANSWER_TIMEOUT_MS) { pending.await() }
    } catch (e: TimeoutCancellationException) {
        voiceError = "El modelo no respondió a tiempo."
        ""
    } finally {
        if (voiceAnswer === await) voiceAnswer = null
        canalFrases?.close()
    }
}

/**
 * Prepara un texto para leerlo en voz alta: sin markdown y sin pasarse de
 * largo.
 */
internal fun ChatViewModel.textForSpeech(text: String): String {
    val plain = plainForSpeech(text)
    val max = config.voice.maxSpeakChars
    if (max <= 0 || plain.length <= max) return plain
    val cut = plain.take(max)
    // Si hay un punto antes del corte, se corta ahí: queda una frase entera.
    val lastStop = cut.indexOfLast { it == '.' || it == '!' || it == '?' }
    val head = if (lastStop > max / 2) cut.take(lastStop + 1) else cut.trimEnd()
    return "$head…"
}

/**
 * Quita el markdown de un texto para poder leerlo en voz alta.
 *
 * Los bloques de código se reemplazan por "(código)": leerlos palabra por
 * palabra no sirve de nada.
 */
internal fun plainForSpeech(text: String): String {
    var out = text.replace(Regex("```[\\s\\S]*?```"), " (código) ")
    out = out.replace(Regex("`([^`]*)`"), "$1")
    out = out.replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    out = out.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
    out = out.replace(Regex("(?m)^#{1,6}\\s*"), "")
    out = out.replace("**", "").replace("__", "")
    out = out.replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
    out = out.replace(Regex("\\s+"), " ").trim()
    return out
}

/* ---------------------------------------------------------------------------
 * Whisper local: el binario (whisper-cli) y el modelo.
 * ------------------------------------------------------------------------- */

/**
 * Busca `whisper-cli` sin descargar nada (propio, oficial instalado o PATH) y
 * lo informa. Ya no guarda la ruta: el oficial se resuelve solo en cada uso.
 */
internal fun ChatViewModel.detectWhisperBinary() {
    val found = whisper.findBinary()
    if (found == null) {
        voiceError = whisper.noBinaryError().message
        return
    }
    voiceStatus = "whisper-cli encontrado: $found"
}

/**
 * Descarga el `whisper-cli` oficial de las releases de whisper.cpp en la
 * variante del equipo (o aplica una actualización pendiente). Si ya está,
 * no descarga nada.
 */
internal fun ChatViewModel.installWhisper() {
    scope.launch {
        try {
            voiceStatus = "Preparando whisper.cpp…"
            val path = whisper.ensureReady { p ->
                voiceStatus = p.message + (p.percent?.let { " · $it%" } ?: "")
            }
            voiceStatus = "whisper.cpp listo: $path"
        } catch (e: kotlinx.coroutines.CancellationException) {
            voiceStatus = "Descarga cancelada."
        } catch (e: Exception) {
            voiceError = friendly(e)
        } finally {
            refreshBinarios()
        }
    }
}

/** ¿El modelo de voz configurado existe en disco? */
internal fun ChatViewModel.whisperModelReady(): Boolean {
    val path = config.voice.stt.whisperModelPath.trim()
    if (path.isEmpty()) return false
    return try {
        // Relativa = dentro del app-home (así se guarda desde la migración v7).
        java.nio.file.Files.isRegularFile(whisper.baseDir.resolve(path))
    } catch (_: Exception) {
        false
    }
}

/* ---------------------------------------------------------------------------
 * Ajustes de voz (pantalla Ajustes → Voz).
 *
 * Cada cambio se persiste al instante, como el resto de los ajustes.
 * ------------------------------------------------------------------------- */

/** Interruptor general de la voz. */
internal fun ChatViewModel.setVoiceEnabled(enabled: Boolean) {
    config = config.copy(voice = config.voice.copy(enabled = enabled)).saveLater()
}

/** Motor de dictado. */
internal fun ChatViewModel.setSttProvider(provider: String) {
    val p = SttProvider.fromName(provider) ?: return
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(provider = p))).saveLater()
}

/** URL base del servicio de transcripción. */
internal fun ChatViewModel.setSttBaseUrl(url: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(baseUrl = url.trim()))).saveLater()
}

/** Modelo de transcripción. */
internal fun ChatViewModel.setSttModel(model: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(model = model.trim()))).saveLater()
}

/** Idioma forzado de la transcripción (vacío = que lo detecte). */
internal fun ChatViewModel.setSttLanguage(language: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(language = language.trim()))).saveLater()
}

/** Ruta del binario de whisper.cpp (vacío = autodetectar). */
internal fun ChatViewModel.setWhisperCliPath(path: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(whisperCliPath = path.trim()))).saveLater()
}

/** Ruta del modelo GGML de whisper. */
internal fun ChatViewModel.setWhisperModelPath(path: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(whisperModelPath = path.trim()))).saveLater()
}

/** Timeout de la transcripción, en segundos. */
internal fun ChatViewModel.setSttTimeoutSeconds(seconds: Long) {
    config = config.copy(
        voice = config.voice.copy(stt = config.voice.stt.copy(timeoutMs = seconds.coerceAtLeast(1) * 1000)),
    ).saveLater()
}

/** Motor de locución. */
internal fun ChatViewModel.setTtsProvider(provider: String) {
    val p = TtsProvider.fromName(provider) ?: return
    // Al elegir sherpa-onnx sin voz previa, queda la de por defecto (Kokoro):
    // la lista de voces se completa en Modelos → Voces.
    val voz = if (p == TtsProvider.SHERPA && config.voice.tts.sherpaVoz.isBlank()) {
        voice.sherpa.CatalogoVoces.POR_DEFECTO
    } else {
        config.voice.tts.sherpaVoz
    }
    config = config.copy(voice = config.voice.copy(tts = config.voice.tts.copy(provider = p, sherpaVoz = voz))).saveLater()
}

/** URL base del servicio de locución. */
internal fun ChatViewModel.setTtsBaseUrl(url: String) {
    config = config.copy(voice = config.voice.copy(tts = config.voice.tts.copy(baseUrl = url.trim()))).saveLater()
}

/** Modelo de locución. */
internal fun ChatViewModel.setTtsModel(model: String) {
    config = config.copy(voice = config.voice.copy(tts = config.voice.tts.copy(model = model.trim()))).saveLater()
}

/** Voz del motor de locución. */
internal fun ChatViewModel.setTtsVoice(voice: String) {
    config = config.copy(voice = config.voice.copy(tts = config.voice.tts.copy(voice = voice.trim()))).saveLater()
}

/** Velocidad de la locución. */
internal fun ChatViewModel.setTtsSpeed(speed: Float) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(speed = speed.coerceIn(0.5f, 2.0f))),
    ).saveLater()
}

/** Timeout de la locución, en segundos. */
internal fun ChatViewModel.setTtsTimeoutSeconds(seconds: Long) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(timeoutMs = seconds.coerceAtLeast(1) * 1000)),
    ).saveLater()
}

/**
 * Aviso de voz lenta (Kokoro) en Modo voz: [mostrar] = true vuelve a mostrarlo.
 * Persiste "no volver a mostrar" para que no reaparezca al reentrar.
 */
internal fun ChatViewModel.setAvisoVozLenta(mostrar: Boolean) {
    config = config.copy(
        voice = config.voice.copy(tts = config.voice.tts.copy(avisoKokoroOculto = !mostrar)),
    ).saveLater()
}

/** Tasa de muestreo de la captura. */
internal fun ChatViewModel.setCaptureSampleRate(rate: Int) {
    config = config.copy(
        voice = config.voice.copy(capture = config.voice.capture.copy(sampleRate = rate.coerceIn(8_000, 48_000))),
    ).saveLater()
}

/** Umbral de silencio (0..1). */
internal fun ChatViewModel.setSilenceThreshold(value: Float) {
    config = config.copy(
        voice = config.voice.copy(capture = config.voice.capture.copy(silenceThreshold = value.coerceIn(0f, 1f))),
    ).saveLater()
}

/** Silencio (ms) que cierra la frase. */
internal fun ChatViewModel.setSilenceTimeoutMs(ms: Long) {
    config = config.copy(
        voice = config.voice.copy(capture = config.voice.capture.copy(silenceTimeoutMs = ms.coerceAtLeast(100))),
    ).saveLater()
}

/** Voz mínima (ms) para dar la frase por válida. */
internal fun ChatViewModel.setMinRecordingMs(ms: Long) {
    config = config.copy(
        voice = config.voice.copy(capture = config.voice.capture.copy(minRecordingMs = ms.coerceAtLeast(0))),
    ).saveLater()
}

/** Tope de la grabación (ms). */
internal fun ChatViewModel.setMaxRecordingMs(ms: Long) {
    config = config.copy(
        voice = config.voice.copy(capture = config.voice.capture.copy(maxRecordingMs = ms.coerceAtLeast(1000))),
    ).saveLater()
}

/** Leer en voz alta las respuestas. */
internal fun ChatViewModel.setSpeakAnswers(on: Boolean) {
    config = config.copy(voice = config.voice.copy(speakAnswers = on)).saveLater()
}

/** Tope de caracteres que se leen en voz alta. */
internal fun ChatViewModel.setMaxSpeakChars(chars: Int) {
    config = config.copy(voice = config.voice.copy(maxSpeakChars = chars.coerceAtLeast(0))).saveLater()
}

/** Espera entre sondeos del estado "ocupado" (ms). */
private const val BUSY_POLL_MS = 120L

/** Espera máxima por respuesta en el chat por voz (ms). */
private const val ANSWER_TIMEOUT_MS = 180_000L
