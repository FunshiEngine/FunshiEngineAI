package app.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.core.ChatNode
import app.core.ChatRow
import app.core.ChatTree
import app.core.GatitoAnimo
import app.core.ModelCatalogKind
import app.core.Screen
import app.core.VozFase
import app.core.UiAttachment
import app.core.finishToolCard
import app.core.UiCitation
import app.core.UiDocsFile
import app.core.UiMessage
import app.core.UiProgress
import app.core.UiToolCall
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import llm.api.OpenAiCompatibleGateway
import llm.catalog.HfGgufFile
import llm.catalog.HfRepoHit
import llm.catalog.HuggingFaceDownloader
import llm.catalog.ModelEntry
import llm.catalog.ModelManager
import llm.catalog.ModelOpProgress
import llm.config.ApiPreset
import llm.config.ChatMessage
import llm.config.LlmMode
import llm.config.ModelPreset
import llm.error.LlmException
import llm.service.LlmService
import rag.agent.AgentEvent
import rag.agent.AgentLoop
import rag.agent.PermissionDecision
import rag.agent.PermissionRequest
import rag.agent.ToolContext
import rag.agent.ToolRegistry
import rag.config.AppConfig
import rag.config.AppPaths
import rag.config.ColorProfile
import rag.engine.RagEngine
import rag.mcp.DefaultMcpConnector
import rag.mcp.McpManager
import rag.mcp.McpServerStatus
import rag.retrieval.KnowledgeBase
import rag.store.ChatStore
import rag.store.StoredMessage
import rag.store.StoredToolCall
import rag.voice.VoiceModelManager
import voice.catalog.VoiceModelEntry
import voice.local.SherpaManager
import voice.local.WhisperManager
import voice.api.TextToSpeechGateway
import voice.service.VoiceService
import voice.session.LectorEnVoz
import voice.session.VoiceSession
import voice.sherpa.EstadoVoz
import voice.sherpa.GestorVoces

/**
 * Estado y flujo del chat: qué se ve en pantalla y qué se le pide al modelo.
 *
 * Este archivo es el núcleo (estado, tema y envío). Las operaciones se
 * reparten en archivos siblings como funciones de extensión sobre el
 * ViewModel, que sigue siendo el dueño del estado:
 *
 *  · [ChatLibrary] — árbol de chats/carpetas y persistencia.
 *  · [ChatEngine] — arranque del motor, gateway y documentación.
 *  · [ChatCatalog] — catálogo de modelos y de APIs remotas.
 *  · [ChatCommands] — comandos de barra (`/help`, `/model`, `/tools`…).
 */
class ChatViewModel {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Lectura en voz alta pedida desde un mensaje (se cancela al pedir otra). */
    internal var lecturaVozJob: Job? = null
    /** Prueba de una voz del catálogo (Modelos → Voces). */
    internal var pruebaVozJob: Job? = null
    /** Lector en curso: permite cortar el audio además de la corrutina. */
    internal var lectorVozActual: LectorEnVoz? = null
    /**
     * Config de la app.
     *
     * Es **estado de Compose** (`mutableStateOf`), no un `var` pelado: las
     * pantallas de Ajustes leen `vm.config.<sección>` y la muestran
     * (interruptores, campos, selectores). Si la config no fuera observable,
     * guardar un cambio no repintaría nada y el control seguiría marcando el
     * valor viejo (el interruptor de la voz "no se activaba").
     */
    internal var config by mutableStateOf(AppConfig.loadOrCreate())
    // Ambos servicios leen la config EN CADA ARRANQUE vía lambda ({ config.llm }):
    // si reciben la copia del constructor, activar una API o modelo no tiene efecto
    // y el arranque sigue exigiendo el modelo local (localhost) de la config inicial.
    internal val llmService = LlmService({ config.llm }, AppPaths.home)
    internal val models = ModelManager({ config.llm }, AppPaths.home) { updated ->
        config = config.copy(llm = updated).saveLater()
    }
    internal val kb = KnowledgeBase(config.rag)
    internal var engine: RagEngine? = null
    /**
     * Herramientas disponibles para el modelo (el AgentLoop las ejecuta).
     *
     * Se arma con la configuración actual (ver `rebuildLocalTools`): los topes
     * de tamaño, el motor de LaTeX y el interruptor general salen de la config.
     */
    internal val tools = ToolRegistry()
    /** Servidores MCP (F7/F8): estado y herramientas descubiertas. */
    internal var mcp = McpManager(DefaultMcpConnector(config.mcp.timeoutMs), config.mcp.servers)
    /** Estado por servidor para la pantalla MCP (reactivo). */
    var mcpEstados by mutableStateOf(listOf<McpServerStatus>())
    /** ¿Hay una conexión MCP en curso? */
    var mcpConectando by mutableStateOf(false)
    /** Serializa los refrescos: dos reconexiones a la vez abrirían servidores de más. */
    internal val mcpMutex = Mutex()
    internal var mcpPendientes = 0
    /**
     * Voz (V1): elige los motores de dictado y locución según la config.
     * La config se lee en cada llamada (lambda), como en `LlmService`.
     */
    /**
     * whisper-cli oficial (P1): se descarga de las releases de whisper.cpp en la
     * variante del hardware, igual que `llama-server`. Nada se compila.
     */
    internal val whisper = WhisperManager(
        { config.voice },
        AppPaths.home,
        autoActualizar = { config.llm.autoActualizarBinarios },
    )
    /**
     * sherpa-onnx oficial (P5): voces neuronales locales (Kokoro/Piper), sin
     * depender de espeak-ng. Se descarga y actualiza como whisper y llama.
     */
    internal val sherpa = SherpaManager(
        { config.voice },
        AppPaths.home,
        autoActualizar = { config.llm.autoActualizarBinarios },
    )
    /** Voces neuronales descargadas en `<app-home>/models/voces`. */
    internal val vocesSherpa = GestorVoces({ AppPaths.home.resolve(config.voice.vocesDir) })
    internal val voiceService = VoiceService({ config.resolvedVoice(llmService.credentials) }, whisper, sherpa)
    /**
     * Modelos de **voz** (V2): catálogo, descarga y activación de los
     * `.bin` de whisper.cpp.
     *
     * Es un gestor **aparte** del de los LLM: activar un modelo de voz
     * escribe en `voice.stt.whisperModelPath` y **nunca** toca el motor de
     * inferencia.
     */
    internal val voiceModels = VoiceModelManager({ config.voice }, AppPaths.home) { updated ->
        config = config.copy(voice = updated).saveLater()
    }
    internal var chatJob: Job? = null
    /** Cola de mensajes pendientes mientras no hay engine listo. */
    internal val pendingMessages = mutableListOf<Pair<String, List<ChatMessage>>>()

    var screen by mutableStateOf(Screen.CHAT)  // ¡Chat visible YA!
        internal set
    /** Diagrama que el chat pidió abrir en la pantalla UML (P10). */
    var umlSolicitud by mutableStateOf<String?>(null)
        internal set
    var messages by mutableStateOf(listOf<UiMessage>())
        internal set
    var status by mutableStateOf("Inicializando modelo en segundo plano…")
        internal set
    var ready by mutableStateOf(false)
        internal set
    var busy by mutableStateOf(false)
        internal set
    /** Estado legible mientras el modelo piensa, razona o ejecuta una herramienta. */
    var estadoGeneracion by mutableStateOf("")
        internal set
    /** Hay mensajes esperando en cola (modelo aún cargando) → se puede cancelar el envío. */
    var queued by mutableStateOf(false)
        internal set
    /** Mensajes escritos mientras la IA responde (se envían juntos al terminar). */
    var queuedMessages by mutableStateOf(listOf<String>())
        internal set
    /** Error visible en banner (distinto del status de carga). */
    var error by mutableStateOf("")
        internal set
    /** Progreso de la operación en curso (descarga de modelo o arranque). */
    var progress by mutableStateOf<UiProgress?>(null)
        internal set
    var modelEntries by mutableStateOf(listOf<ModelEntry>())
        internal set
    /** Catálogo de modelos de voz (V2): estado en pantalla. */
    var voiceModelEntries by mutableStateOf(listOf<VoiceModelEntry>())
        internal set
    /** Progreso de la descarga de un modelo de voz (V2, separado del LLM). */
    var voiceProgress by mutableStateOf<UiProgress?>(null)
        internal set
    var apiPresets by mutableStateOf(listOf<ApiPreset>())
        internal set
    var activeApiId by mutableStateOf<String?>(null)
        internal set
    var activeModelLabel by mutableStateOf("")
        internal set
    /** Puerto del servidor local (editable desde la pestaña Motor). */
    var localPort by mutableStateOf(config.llm.localPort)
        internal set
    /** Buscar versiones nuevas de llama.cpp/whisper.cpp al arrancar (pestaña Motor). */
    var autoActualizarBinarios by mutableStateOf(config.llm.autoActualizarBinarios)
        internal set
    /** Estado del `llama-server` oficial (versiones, variante, hardware); null = sin leer. */
    var binarioLlama by mutableStateOf<UiBinario?>(null)
        internal set
    /** Estado del `whisper-cli` oficial. */
    var binarioWhisper by mutableStateOf<UiBinario?>(null)
        internal set
    /** Estado del `sherpa-onnx-offline-tts` oficial (P5). */
    var binarioSherpa by mutableStateOf<UiBinario?>(null)
        internal set
    /** Resultado de la última búsqueda de versiones o cambio de variante de llama.cpp. */
    var mensajeLlama by mutableStateOf("")
        internal set
    /** Lo mismo para whisper.cpp (cada tarjeta muestra sólo lo suyo). */
    var mensajeWhisper by mutableStateOf("")
        internal set
    /** Lo mismo para sherpa-onnx (P5). */
    var mensajeSherpa by mutableStateOf("")
        internal set
    /** Voces neuronales del catálogo y su estado en disco (P5). */
    var estadosVozSherpa by mutableStateOf(listOf<EstadoVoz>())
        internal set
    /** Voz que se está descargando (null = ninguna). */
    var vozSherpaDescargando by mutableStateOf<String?>(null)
        internal set
    /** Porcentaje de la descarga en curso (null = indeterminado). */
    var vozSherpaProgreso by mutableStateOf<Int?>(null)
        internal set
    /** Voz que se está escuchando en "Probar" (null = ninguna). */
    var vozSherpaProbando by mutableStateOf<String?>(null)
        internal set
    /** Catálogo de Modelos que se muestra: texto, dictado o voces (P5). */
    var modelsKind by mutableStateOf(ModelCatalogKind.TEXT)
        internal set
    /** ¿Suena una lectura pedida desde el botón de un mensaje? */
    var leyendoRespuesta by mutableStateOf(false)
        internal set
    /** true mientras se buscan versiones a pedido del usuario. */
    var buscandoBinario by mutableStateOf(false)
        internal set
    /** Proveedores de API con su clave enmascarada (pantalla Motor → Proveedores). */
    var proveedores by mutableStateOf(listOf<UiProveedor>())
        internal set
    /** Último mensaje por proveedor: (keyId, texto). */
    var mensajeProveedor by mutableStateOf<Pair<String, String>?>(null)
        internal set
    /** Modelos listados por proveedor (keyId → nombres). */
    var modelosProveedor by mutableStateOf(mapOf<String, List<String>>())
        internal set
    /** keyId del proveedor que se está consultando (null = ninguno). */
    var proveedorOcupado by mutableStateOf<String?>(null)
        internal set
    /** true mientras se prueba una conexión de API ("Probar conexión"). */
    var testing by mutableStateOf(false)
        internal set
    /** Resultado de la última prueba de conexión (texto para la UI). */
    var testResult by mutableStateOf("")
        internal set
    /** Tema oscuro (persistido en app-config.json). */
    var isDark by mutableStateOf(config.llm.uiDark)
        internal set
    /** Color de acento en ARGB Int (persistido en app-config.json). */
    var accentColor by mutableStateOf(config.llm.uiAccent)
        internal set
    /** Nivel de thinking/razonamiento activo ("off"|"low"|"medium"|"high"). */
    var thinking by mutableStateOf(config.llm.thinking)
        internal set
    /** Potencia de respuesta activa ("low"|"medium"|"high"). */
    var power by mutableStateOf(config.llm.power)
        internal set
    /** Perfiles de color guardados por el usuario. */
    var colorProfiles by mutableStateOf(config.uiColorProfiles)
        internal set
    /** Árbol de chats/carpetas (modelo en memoria del sidebar). */
    internal val tree = ChatTree()
    /** Filas visibles del sidebar (árbol aplanado según carpetas expandidas). */
    var chatRows by mutableStateOf(listOf<ChatRow>())
        internal set
    /** Ids de las carpetas actualmente expandidas. */
    var expandedIds by mutableStateOf(setOf<String>())
        internal set
    /** Id del chat activo. */
    var activeChatId by mutableStateOf("")
        internal set
    /** Barra lateral colapsada a sólo iconos (P3, se recuerda). */
    var sidebarCollapsed by mutableStateOf(config.ui.sidebarCollapsed)
        internal set
    /** Veces que se ejecutó cada comando (orden de las sugerencias del redactor). */
    var commandUsage by mutableStateOf(config.ui.commandUsage)
        internal set
    /** Imágenes adjuntas al mensaje que se está escribiendo (P4, rutas relativas). */
    var adjuntos by mutableStateOf(listOf<String>())
        internal set
    /** Texto del buscador de chats de la barra lateral ("" = árbol normal). */
    var chatQuery by mutableStateOf("")
        internal set
    /** Resultado seleccionado del buscador (↑/↓ y Enter abren éste). */
    var searchSel by mutableStateOf(0)
        internal set
    /** Intentos de título por LLM hechos por chat (máx. 2 por sesión). */
    internal val titleAttempts = HashMap<String, Int>()
    /** Modo del chat: "GENERAL" (libre) u "DOCS" (RAG sobre documentación). */
    var chatMode by mutableStateOf(config.llm.chatMode)
        internal set
    /**
     * Petición de permiso esperando respuesta del usuario (null = no hay
     * ninguna). La UI la muestra como diálogo y la responde con
     * [answerPermission].
     */
    var permissionRequest by mutableStateOf<PermissionRequest?>(null)
        internal set
    /** Respuesta pendiente de la petición de permiso (la resuelve la UI). */
    internal var permissionAnswer: CompletableDeferred<PermissionDecision>? = null

    // ---- voz (V1) ----

    /**
     * Texto del redactor. Vive en el ViewModel (y no en el composable) para
     * que la voz pueda escribir en él: el dictado deja el texto transcrito
     * **aquí**, listo para que el usuario lo revise y lo envíe.
     */
    var composerInput by mutableStateOf("")
        internal set

    /** El micrófono está grabando (dictado o chat por voz). */
    var voiceListening by mutableStateOf(false)
        internal set

    /** Se está reproduciendo la respuesta por el altavoz. */
    var voiceSpeaking by mutableStateOf(false)
        internal set

    /** El chat por voz está activo (bucle escuchar → responder → hablar). */
    var voiceActive by mutableStateOf(false)
        internal set

    /** Último texto transcrito (o el que se está por hablar). */
    var voiceTranscript by mutableStateOf("")
        internal set

    /** Estado del chat por voz ("Escuchando…", "Pensando…", "Hablando…"). */
    var voiceStatus by mutableStateOf("")
        internal set

    /** Error de voz (micrófono, motor o configuración): se muestra en la barra. */
    var voiceError by mutableStateOf("")
        internal set

    /** Corrutina del dictado o del chat por voz. */
    internal var voiceJob: Job? = null

    // ---- modo voz (P7) ----
    //
    // Todo vive sólo en memoria: el modo no tiene preferencias persistidas
    // (config v11 queda para cuando haga falta).

    /** El modo voz dedicado está abierto y con el bucle en marcha. */
    var vozModoActivo by mutableStateOf(false)
        internal set

    /** Fase visible (escuchando, pensando, hablando, error). */
    var vozFase by mutableStateOf(VozFase.INACTIVA)
        internal set

    /** Ánimo del gatito (reglas locales sobre el texto). */
    var vozAnimo by mutableStateOf(GatitoAnimo.NEUTRA)
        internal set

    /** Cuándo cambió el ánimo por última vez (histéresis, ms epoch). */
    internal var vozAnimoDesdeMs: Long = 0L

    /** Nivel de audio 0..1 (micrófono al escuchar, salida al hablar). */
    var vozNivel by mutableStateOf(0f)
        internal set

    /** Lo que se entendió del usuario (subtítulo de una línea). */
    var vozSubtituloUsuario by mutableStateOf("")
        internal set

    /** Frase que está sonando (subtítulo de una línea). */
    var vozSubtituloGatito by mutableStateOf("")
        internal set

    /** Fin de la escucha -> primer audio del último turno (ms); null = sin dato. */
    var vozLatenciaMs by mutableStateOf<Long?>(null)
        internal set

    /** Lectura del turno actual: se cancela sola al interrumpir. */
    internal var vozLecturaJob: Job? = null

    /** Lector en curso del modo (para cortar el audio, no sólo la corrutina). */
    internal var vozLector: LectorEnVoz? = null

    /** Sesión preparada al entrar al modo; el micrófono se abre al Comenzar. */
    internal var vozSesion: VoiceSession? = null

    /** Motor de locución del modo (la muletilla se sintetiza una vez). */
    internal var vozTts: TextToSpeechGateway? = null

    /** Sondeo del nivel real de audio para el avatar (~30 Hz). */
    internal var vozNivelJob: Job? = null

    /**
     * Respuesta que el chat por voz está esperando.
     *
     * Es el **único punto de enganche** entre la voz y el chat: el ViewModel
     * la completa cuando termina una respuesta y la capa de voz la espera.
     * Así el chat por voz usa el mismo `send()` que el chat de texto (RAG,
     * herramientas, permisos y citas incluidos) sin duplicar nada.
     *
     * Lleva la pregunta para poder distinguir la respuesta que esperaba la
     * voz de la de otro mensaje (si el usuario escribe mientras la voz
     * espera).
     */
    internal var voiceAnswer: VoiceAwait? = null

    init {
        // Carga el árbol guardado y activa el primer chat (o crea uno vacío).
        tree.loadFrom(ChatStore.load())
        if (tree.firstChatId() == null) {
            tree.addChild(null, ChatNode.Chat(newChatId(), "Chat nuevo"))
        }
        activeChatId = tree.firstChatId() ?: ""
        messages = (tree.nodeOf(activeChatId) as? ChatNode.Chat)
            ?.messages?.map { ChatMessages.toUi(it) } ?: emptyList()
        refreshRows()
        refreshLists()
        // Las herramientas dependen de la config (topes, motor de LaTeX).
        rebuildLocalTools()
        // Arranque en background: NO bloquea la UI
        scope.launch { boot() }
    }

    internal fun newChatId(): String = "chat-${System.currentTimeMillis()}-${(0..9999).random()}"

    /** Cambia el tema y lo persiste. */
    fun setTheme(dark: Boolean, accent: Int) {
        isDark = dark
        accentColor = accent
        config = config.copy(llm = config.llm.copy(uiDark = dark, uiAccent = accent)).saveLater()
    }

    /** Escribe en el redactor (lo usa el teclado y el dictado por voz). */
    fun setComposerInput(text: String) {
        composerInput = text
    }

    /** Cambia el nivel de thinking (razonamiento) y lo persiste. */
    fun changeThinking(level: String) {
        val l = level.lowercase().let { if (it in THINKING_LEVELS) it else "off" }
        thinking = l
        config = config.copy(llm = config.llm.copy(thinking = l)).saveLater()
        restartGateway()
    }

    /** Cambia la potencia de respuesta y la persiste. */
    fun changePower(level: String) {
        val l = level.lowercase().let { if (it in POWER_LEVELS) it else "medium" }
        power = l
        config = config.copy(llm = config.llm.copy(power = l)).saveLater()
        restartGateway()
    }

    // ---- perfiles de color ----

    /** Guarda el tema+accento actual como perfil con el nombre dado. */
    fun saveColorProfile(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val profile = ColorProfile(n, isDark, accentColor)
        val list = (config.uiColorProfiles.filterNot { it.name.equals(n, true) } + profile)
        colorProfiles = list
        config = config.copy(uiColorProfiles = list).saveLater()
    }

    /** Aplica un perfil de color guardado. */
    fun applyColorProfile(profile: ColorProfile) {
        setTheme(profile.dark, profile.accent)
    }

    /** Borra un perfil de color por nombre. */
    fun deleteColorProfile(name: String) {
        val list = config.uiColorProfiles.filterNot { it.name.equals(name, true) }
        colorProfiles = list
        config = config.copy(uiColorProfiles = list).saveLater()
    }



    fun go(target: Screen) {
        error = ""
        testResult = ""
        screen = target
        if (target == Screen.MCP) refreshMcpTools()
        if (target == Screen.MODELS || target == Screen.APIS || target == Screen.SETTINGS) refreshLists()
    }

    /** Abre Modelos en el catálogo indicado (texto, dictado o voces). */
    fun abrirCatalogo(kind: ModelCatalogKind) {
        modelsKind = kind
        go(Screen.MODELS)
    }

    fun dismissError() {
        error = ""
        testResult = ""
    }

    /**
     * Envía [text]. [imagenes] null = las adjuntas en el redactor (y las
     * consume); regenerar y editar pasan las del mensaje original.
     */
    fun send(text: String, imagenes: List<String>? = null) {
        val imgs = imagenes ?: adjuntos
        if (text.isBlank() && imgs.isEmpty()) return
        // Sólo imágenes: una pregunta por defecto (el mensaje no queda vacío).
        val trimmed = text.trim().ifEmpty { "¿Qué hay en esta imagen?" }
        // La IA está respondiendo: el texto se encola y se enviará junto con
        // los demás en un solo mensaje (uno debajo del otro) al terminar.
        if (busy) {
            // Las imágenes no se encolan: quedan en el redactor hasta el próximo envío.
            if (imagenes == null && adjuntos.isNotEmpty()) {
                status = "Esperá a que termine la respuesta para enviar imágenes."
                return
            }
            queuedMessages = queuedMessages + trimmed
            status = "${queuedMessages.size} mensaje(s) en cola — se enviarán juntos al terminar la respuesta."
            return
        }
        // Comandos de chat: se procesan localmente, sin tocar el modelo.
        if (trimmed.startsWith("/") && imgs.isEmpty()) {
            handleCommand(trimmed)
            return
        }
        if (imgs.isNotEmpty() && !puedeVerImagenes()) {
            error = motivoSinVision()
            return
        }
        if (imagenes == null) adjuntos = emptyList()
        // Historial: el último mensaje con imágenes las conserva (P4).
        val history = historialConImagenes(messages)
        // Añadir mensaje del usuario + placeholder vacío del asistente (se muestra indicador de razonamiento).
        messages = messages + UiMessage("user", trimmed, images = imgs) + UiMessage("assistant", "")
        
        if (engine == null || !ready) {
            // Encolar para cuando el modelo esté listo
            pendingMessages.add(trimmed to history)
            queued = true
            estadoGeneracion = "Esperando a que cargue el modelo"
            status = "Mensaje encolado — el modelo se está cargando…"
            return
        }
        
        sendInternal(trimmed, history)
    }

    /** Lógica interna de envío (engine garantizado no-nulo y ready=true). */
    internal fun sendInternal(text: String, history: List<ChatMessage>) {
        val eng = engine!!
        // Chat al que pertenece esta respuesta: si mientras generamos se borra
        // o cambia de chat, los callbacks NO tocan el chat nuevo (sólo busy).
        val originChatId = activeChatId
        busy = true
        estadoGeneracion = "Pensando"
        error = ""
        testResult = ""
        chatJob?.cancel()
        // Imágenes del turno (P4): las del mensaje del usuario que se responde.
        val imgsTurno = messages.lastOrNull { it.role == "user" }?.images.orEmpty()
        val hayImagenes = imgsTurno.isNotEmpty() || history.any { it.images.isNotEmpty() }
        // Quién ve las imágenes: el motor, la API de visión o nadie (se quitan).
        val vision = if (hayImagenes) destinoVision() else null
        // Sólo una respuesta útil habilita el título por LLM (P9).
        var respuestaOk = false
        val stream = StreamingBuffer()
        var sourceLabels = emptyList<String>()
        val esperaVoz = voiceAnswer?.takeIf { it.question == text }
        val segmentadorVoz = if (esperaVoz?.canalFrases != null) {
            SegmentadorVoz(maxChars = config.voice.maxSpeakChars)
        } else null
        chatJob = scope.launch {
            try {
                val useDocs = chatMode == "DOCS"
                val prepared = withContext(Dispatchers.IO) {
                    val p = eng.prepare(text, history, useDocs)
                    val conTurno = p.messages.toMutableList().also { ms ->
                        val i = ms.indexOfLast { it.role == "user" }
                        if (i >= 0 && imgsTurno.isNotEmpty()) ms[i] = ms[i].copy(images = imgsTurno)
                    }
                    p.copy(messages = conImagenes(conTurno, vision?.baseUrl.orEmpty(), ve = vision != null))
                }
                sourceLabels = prepared.sources.map { it.label }.distinct()
                // Camino nativo (`tool_calls` del protocolo OpenAI) sólo REMOTO;
                // LOCAL usa catálogo por prompt con bloque delimitado. Si
                // responde la API de visión, también es remoto.
                val native = config.llm.mode == LlmMode.REMOTE || vision?.gateway != null
                val loop = AgentLoop(vision?.gateway ?: eng.gateway, tools, native, config.tools.timeoutMs)

                // Contexto de herramientas: carpeta de salidas del chat,
                // permisos ya concedidos en ese chat y la vía para preguntar.
                val ctx = ToolContext(
                    chatId = originChatId,
                    outputsDir = outputsDirFor(originChatId),
                    grantedCategories = grantedCategories(originChatId),
                    requestPermission = { req -> askPermission(req) },
                )

                // El agente acumula en IO; este hijo (en el hilo principal) pinta lo
                // acumulado a lo sumo una vez por cuadro.
                val refresh = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
                val estadoVivo = java.util.concurrent.atomic.AtomicReference("Pensando")
                val painter = launch {
                    while (refresh.receiveCatching().isSuccess) {
                        val snap = stream.snapshot()
                        estadoGeneracion = estadoVivo.get()
                        if (activeChatId == originChatId) {
                            updateLast(snap.text, sourceLabels, snap.cards, snap.attachments)
                        }
                        delay(StreamingBuffer.FRAME_MS)
                    }
                }
                val answer = try {
                    withContext(Dispatchers.IO) {
                        loop.run(prepared.messages, ctx) { ev ->
                            when (ev) {
                                is AgentEvent.Text -> {
                                    stream.append(ev.delta)
                                    val textoActual = stream.snapshot().text
                                    val abreThink = textoActual.lastIndexOf("<think")
                                    val cierraThink = textoActual.lastIndexOf("</think>")
                                    estadoVivo.set(
                                        when {
                                            abreThink >= 0 && cierraThink < abreThink -> "Razonando"
                                            textoActual.isBlank() -> "Pensando"
                                            else -> ""
                                        },
                                    )
                                    if (segmentadorVoz != null && esperaVoz?.canalFrases != null) {
                                        for (frase in segmentadorVoz.agregar(ev.delta)) {
                                            esperaVoz.canalFrases.trySend(frase)
                                        }
                                    }
                                }
                                is AgentEvent.ToolStart -> {
                                    estadoVivo.set("Usando ${ev.name}")
                                    stream.updateCards {
                                        it + UiToolCall(ev.name, ev.argsJson, null, "", ev.callId)
                                    }
                                }
                                is AgentEvent.ToolEnd -> {
                                    estadoVivo.set("Razonando")
                                    stream.updateCards { it.finishToolCard(ev.callId, ev.name, ev.ok, ev.result) }
                                    // Archivos producidos por la herramienta (adjuntos).
                                    if (ev.artifacts.isNotEmpty()) {
                                        stream.addAttachments(
                                            ev.artifacts.map { UiAttachment(it.name, it.path, it.sizeBytes, it.mime) },
                                        )
                                    }
                                }
                            }
                            refresh.trySend(Unit)
                        }
                    }
                } finally {
                    refresh.close()
                    painter.cancel()
                }
                if (segmentadorVoz != null && esperaVoz?.canalFrases != null) {
                    for (frase in segmentadorVoz.vaciar()) {
                        esperaVoz.canalFrases.trySend(frase)
                    }
                    esperaVoz.canalFrases.close()
                }
                val (_, cards, attachments) = stream.snapshot()
                if (activeChatId == originChatId) {
                    // Modo Docs: se comprueba que las citas estén respaldadas
                    // por la fuente que citan (F9). Es determinista: no llama
                    // al modelo ni a la red.
                    val citation = if (useDocs && prepared.sources.isNotEmpty()) {
                        val report = eng.verify(answer.text, prepared.sources)
                        UiCitation(report.verified, report.unsupported, report.unknownCount)
                    } else {
                        null
                    }
                    updateLast(answer.text, sourceLabels, cards, attachments, citation)
                } else {
                    // El usuario cambió de chat (o creó otro) mientras respondíamos:
                    // la respuesta va igual a SU chat. Antes se perdía y el chat
                    // quedaba con la pregunta sola.
                    guardarRespuestaEn(originChatId, UiMessage("assistant", answer.text, sourceLabels, cards, attachments))
                }
                // El chat por voz espera esta respuesta para leerla en voz
                // alta: se le entrega por el único punto de enganche que hay
                // entre la voz y el chat.
                voiceAnswer?.let { pending ->
                    voiceAnswer = null
                    pending.canalFrases?.close()
                    // Sólo es la respuesta esperada si la pregunta es la misma
                    // que la voz mandó (si el usuario escribió otra cosa
                    // mientras tanto, la voz sigue esperando).
                    if (pending.question == text) {
                        pending.deferred.complete(answer.text)
                    } else {
                        pending.deferred.complete("")
                    }
                }
                respuestaOk = answer.text.isNotBlank()
            } catch (e: CancellationException) {
                // Si se cancela la generación, la voz no queda esperando.
                voiceAnswer?.let { pending ->
                    voiceAnswer = null
                    pending.canalFrases?.close()
                    pending.deferred.complete("")
                }
                val snap = stream.snapshot()
                val limpio = recortarTextoInterrumpido(snap.text)
                val hayContenido = limpio.isNotBlank() || snap.cards.isNotEmpty() || snap.attachments.isNotEmpty()
                if (activeChatId == originChatId) {
                    if (hayContenido) {
                        updateLast(limpio, sourceLabels, snap.cards, snap.attachments)
                    } else {
                        updateLast("(detenido antes de responder)")
                    }
                } else if (hayContenido) {
                    guardarRespuestaEn(originChatId, UiMessage("assistant", limpio, sourceLabels, snap.cards, snap.attachments))
                }
                status = "Generación detenida."
            } catch (e: Exception) {
                voiceAnswer?.let { pending ->
                    voiceAnswer = null
                    pending.canalFrases?.close()
                    pending.deferred.complete("")
                }
                if (activeChatId == originChatId) updateLast("⚠ ${friendly(e)}")
                else guardarRespuestaEn(originChatId, UiMessage("assistant", "⚠ ${friendly(e)}"))
            } finally {
                vision?.gateway?.close()
                estadoGeneracion = ""
                busy = false
                // Sólo persiste si seguimos en el mismo chat; si no, el historial
                // ajeno ya quedó guardado por quien lo cambió/borró.
                if (activeChatId == originChatId) persistActiveChat()
                // Título por LLM una sola vez (si el nombre sigue automático).
                quizasGenerarTitulo(originChatId, respuestaOk)
                // Si el usuario escribió mientras respondíamos, todo lo encolado
                // se envía ahora como UN solo mensaje (uno debajo del otro).
                flushSendQueue()
            }
        }
    }

    /**
     * Une los mensajes encolados mientras la IA respondía y los envía como
     * UN solo texto, con un salto de línea en blanco entre cada uno.
     * (La cancelación limpia la cola antes, así que no se envía nada.)
     */
    private fun flushSendQueue() {
        if (queuedMessages.isEmpty()) return
        val combined = queuedMessages.joinToString("\n\n")
        queuedMessages = emptyList()
        send(combined, imagenes = emptyList())
    }

    /** Cancela la generación en curso (botón Detener) o desencola mensajes pendientes. */
    fun cancel() {
        // La detención descarta también lo encolado mientras respondía:
        // si el usuario paró, no se dispara nada automático después.
        queuedMessages = emptyList()
        chatJob?.cancel()
        // Si el chat por voz esperaba una respuesta que ya no va a llegar
        // (mensaje en cola descartado), se suelta: no queda esperando.
        voiceAnswer?.let { pending ->
            voiceAnswer = null
            pending.canalFrases?.close()
            pending.deferred.complete("")
        }
        if (pendingMessages.isNotEmpty()) {
            pendingMessages.clear()
            queued = false
            estadoGeneracion = ""
            val last = messages.lastOrNull()
            if (last?.role == "assistant" && (last.text.isBlank() || last.text == "…")) {
                updateLast("(detenido antes de responder)")
            }
            status = "Envío cancelado."
            persistActiveChat()
        }
    }

    /** Descarta los mensajes encolados mientras la IA responde. */
    fun clearQueue() {
        if (queuedMessages.isEmpty()) return
        queuedMessages = emptyList()
        status = "Cola descartada."
    }

    /** Quita UN mensaje de la cola (los demás siguen esperando). */
    fun removeQueued(index: Int) {
        if (index !in queuedMessages.indices) return
        queuedMessages = queuedMessages.filterIndexed { i, _ -> i != index }
        if (queuedMessages.isEmpty()) status = "Cola descartada."
    }

    /**
     * Reinicia la respuesta del modelo: quita esa respuesta y reenvía el
     * mensaje del usuario que la provocó (con el historial previo intacto).
     * Corta el turno completo: la respuesta vieja y todo lo posterior quedan descartados.
     */
    fun regenerate(index: Int) {
        if (busy || index !in messages.indices || messages[index].role != "assistant") return
        val userIndex = (index - 1 downTo 0).firstOrNull { messages[it].role == "user" } ?: return
        val userText = messages[userIndex].text
        if (userText.isBlank() || userText == "…") return
        val imgs = messages[userIndex].images
        messages = messages.take(userIndex)
        send(userText, imgs)
    }

    /**
     * Borra un mensaje del historial. Si es del usuario, también se borra la
     * respuesta del modelo que le sigue (para no dejar un "pregunta sin respuesta").
     */
    fun deleteMessage(index: Int) {
        if (busy || index !in messages.indices) return
        val end = if (
            messages[index].role == "user" &&
            index + 1 < messages.size &&
            messages[index + 1].role == "assistant"
        ) {
            index + 2
        } else {
            index + 1
        }
        messages = messages.filterIndexed { i, _ -> i < index || i >= end }
        persistActiveChat()
    }

    /** Edita el texto de un mensaje de usuario y lo REENVÍA (la respuesta vieja se descarta). */
    fun editAndResend(index: Int, newText: String) {
        val text = newText.trim()
        if (text.isBlank() || busy) return
        if (index !in messages.indices || messages[index].role != "user") return
        // Corta el historial en ese punto y vuelve a enviar: la respuesta anterior
        // y los turnos posteriores quedan descartados (como en los chats típicos).
        val imgs = messages[index].images
        messages = messages.take(index)
        send(text, imgs)
    }

    internal fun updateLast(
        text: String,
        sources: List<String> = emptyList(),
        toolCards: List<UiToolCall> = emptyList(),
        attachments: List<UiAttachment> = emptyList(),
        citation: UiCitation? = null,
    ) {
        if (messages.isEmpty()) return
        messages = messages.dropLast(1) +
            messages.last().copy(
                text = text,
                sources = sources,
                toolCalls = toolCards,
                attachments = attachments,
                citation = citation,
            )
    }

    internal fun friendly(e: Throwable): String = when (e) {
        is LlmException -> e.message
        else -> e.message ?: "Error desconocido"
    }

    fun shutdown() {
        scope.cancel()
        // La config y los chats se guardan en segundo plano: lo pendiente se escribe ya.
        rag.store.BackgroundWrites.flush()
        llmService.stop()
        // Los procesos de los servidores MCP se cierran: si no, quedan
        // colgados por debajo de la app.
        runBlocking(Dispatchers.IO) { mcp.close() }
    }

    companion object {
        /** Niveles válidos para el comando /thinking (razonamiento). */
        val THINKING_LEVELS = listOf("off", "low", "medium", "high")
        /** Niveles válidos para el comando /power (potencia de respuesta). */
        val POWER_LEVELS = listOf("low", "medium", "high")
    }
}
