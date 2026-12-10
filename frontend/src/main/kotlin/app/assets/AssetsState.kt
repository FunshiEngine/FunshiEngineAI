package app.assets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chat.ChatViewModel
import assets.agent.PixelAgentEvent
import assets.agent.PixelArtAgent
import assets.bridge.AssetsClient
import assets.bridge.JsonlAssetsBridge
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.DiffusionService
import assets.diffusion.ImageModelCatalog
import assets.diffusion.ImageModelPreset
import assets.pipeline.HybridPipelineRequest
import assets.pipeline.HybridPixelPipeline
import binarios.DescriptorStableDiffusion
import binarios.DetectorHardware
import binarios.GestorBinario
import binarios.Plataforma
import binarios.SistemaReal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import llm.catalog.HuggingFaceDownloader
import llm.config.LlmMode
import rag.agent.ToolContext
import rag.config.AppPaths
import rag.config.FunshiEcosystemRegistry
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Estado del estudio de Assets y Pixel Art (`Screen.ASSETS`, P19).
 *
 * Mismo modelo multi-pestaña con persistencia automática de sesión e historial
 * de versiones que `UmlState` (P16): cada sprite abierto es un [DocumentoAsset]
 * propio con su lienzo, paleta, zoom y pila de deshacer/rehacer; nada se pierde
 * al cerrar la app ni al generar con IA.
 */
class AssetsState(private val vm: ChatViewModel) {

    val documentos = mutableStateListOf<DocumentoAsset>()
    var activaId by mutableStateOf<String?>(null)
        private set

    val activo: DocumentoAsset? get() = documentos.firstOrNull { it.id == activaId }

    var mode by mutableStateOf(vm.config.assets.defaultMode)
    var selectedColorIndex by mutableStateOf(1)
    var prompt by mutableStateOf("")
    var isometric by mutableStateOf(false)
    var removeBackground by mutableStateOf("none")
    var useLcm by mutableStateOf(vm.config.assets.useLcm)
    var showGrid by mutableStateOf(true)
    var sourceImagePath by mutableStateOf<Path?>(null)
        private set

    var running by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf("")
        private set
    var errorMessage by mutableStateOf("")
        private set
    var licenseWarning by mutableStateOf<String?>(null)
        private set
    val stepLogs = mutableStateListOf<String>()

    var cerrando by mutableStateOf<DocumentoAsset?>(null)
        private set
    var historialAbierto by mutableStateOf(false)
        private set
    var historial by mutableStateOf<List<VersionHistorialAsset>>(emptyList())
        private set
    var dialogoDifusionAbierto by mutableStateOf(false)
    var dialogoExportarAbierto by mutableStateOf(false)

    var assetsBinaryPath by mutableStateOf<Path?>(null)
        private set
    var sdBinaryPath by mutableStateOf<Path?>(null)
        private set
    var hardwareSummary by mutableStateOf("Detectando hardware…")
        private set
    var installedPresets by mutableStateOf<Set<String>>(emptySet())
        private set
    var sdBusy by mutableStateOf(false)
        private set
    var sdProgress by mutableStateOf("")
        private set

    var mcpProjects by mutableStateOf<List<String>>(emptyList())
        private set
    var selectedProject by mutableStateOf("")
    var exportRelPath by mutableStateOf("Sprites/pixel_asset.png")

    private var iniciado = false
    private var activeJob: Job? = null
    private var sesionJob: Job? = null
    private val workDir: Path get() = AppPaths.resolve("outputs/assets-studio")
    private val modelsRoot: Path get() = AppPaths.resolve(vm.config.assets.imageModelsDir)

    private val gestorSd: GestorBinario by lazy {
        GestorBinario(DescriptorStableDiffusion, AppPaths.resolve("bin/sd"))
    }

    /** Restaura las pestañas guardadas de la sesión anterior (o abre una nueva) y refresca el entorno. */
    fun iniciar() {
        if (!iniciado) {
            iniciado = true
            val cargada = AssetsSesionStore.cargarSesion()
            if (cargada != null && cargada.pestanias.isNotEmpty()) {
                documentos.clear()
                cargada.pestanias.forEach { documentos.add(AssetsSesionStore.aDocumento(it)) }
                activaId = cargada.activa?.takeIf { id -> documentos.any { it.id == id } }
                    ?: documentos.first().id
            } else if (documentos.isEmpty()) {
                nuevaPestania(vm.config.assets.defaultSize.coerceIn(8, 128), guardar = true)
            }
        }
        refreshEnvironment()
    }

    fun refreshEnvironment() {
        vm.scope.launch {
            assetsBinaryPath = withContext(Dispatchers.IO) {
                FunshiEcosystemRegistry.discoverFunshiAssets(
                    funshiHome = AppPaths.funshiHome,
                    configuredPath = vm.config.assets.funshiAssetsPath,
                )
            }
            val hw = withContext(Dispatchers.IO) {
                runCatching { DetectorHardware(SistemaReal, Plataforma.actual()).detectar() }.getOrNull()
            }
            hardwareSummary = hw?.resumen() ?: "Hardware no detectado"
            sdBinaryPath = withContext(Dispatchers.IO) { resolveSdBinary() }
            installedPresets = withContext(Dispatchers.IO) {
                ImageModelCatalog.presets
                    .filter { ImageModelCatalog.isInstalled(modelsRoot, it) }
                    .map { it.id }
                    .toSet()
            }
            refreshMcpProjects()
        }
    }

    private fun resolveSdBinary(): Path? {
        vm.config.assets.sdBinaryPath.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val p = runCatching { Path.of(raw) }.getOrNull()
            if (p != null && Files.isRegularFile(p)) return p
        }
        return gestorSd.registro().activa?.let { gestorSd.ruta(it) }?.takeIf { Files.isRegularFile(it) }
    }

    fun refreshMcpProjects() {
        vm.scope.launch {
            val tool = vm.tools.byName("mcp__funshi-engine__project.list") ?: return@launch
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    tool.execute(
                        buildJsonObject {},
                        ToolContext(chatId = "assets-studio", outputsDir = workDir),
                    )
                }.getOrNull()
            } ?: return@launch
            if (!res.ok) return@launch
            val names = parseProjectNames(res.render())
            mcpProjects = names
            if (selectedProject.isBlank() && names.isNotEmpty()) {
                selectedProject = names.first()
            }
        }
    }

    private fun parseProjectNames(raw: String): List<String> = runCatching {
        val obj = Json { ignoreUnknownKeys = true }.parseToJsonElement(raw).jsonObject
        val arr = obj["result"]?.jsonObject?.get("projects")?.jsonArray ?: return emptyList()
        arr.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull
                is JsonObject -> el["name"]?.jsonPrimitive?.contentOrNull
                else -> null
            }
        }
    }.getOrDefault(emptyList())

    // --- Gestión de pestañas (mismo flujo que UmlState) ---

    fun nuevaPestania(
        size: Int = vm.config.assets.defaultSize.coerceIn(8, 128),
        tipo: PixelSpriteType = activo?.spriteType ?: PixelSpriteType.ICON,
        guardar: Boolean = true,
    ): DocumentoAsset {
        val n = documentos.size + 1
        val nombre = if (n == 1 && documentos.isEmpty()) "sprite.png" else "sprite_$n.png"
        val doc = DocumentoAsset(
            id = DocumentoAsset.nuevoId(),
            nombre = nombre,
            canvasSize = size.coerceIn(8, 128),
            spriteType = tipo,
            palettePreset = vm.config.assets.defaultPalettePreset,
            palette = FALLBACK_PRESETS[vm.config.assets.defaultPalettePreset] ?: DEFAULT_ENDESGA16,
            pixels = emptyGrid(size.coerceIn(8, 128)),
        )
        documentos.add(doc)
        activaId = doc.id
        selectedColorIndex = selectedColorIndex.coerceIn(-1, doc.palette.lastIndex)
        errorMessage = ""
        if (guardar) guardarSesionAhora()
        return doc
    }

    fun activar(id: String) {
        val doc = documentos.firstOrNull { it.id == id } ?: return
        activaId = id
        selectedColorIndex = selectedColorIndex.coerceIn(-1, doc.palette.lastIndex)
        guardarSesionDiferido()
    }

    fun pestaniaSiguiente(paso: Int) {
        pestaniaVecinaAsset(documentos.map { it.id }, activaId, paso)?.let(::activar)
    }

    fun pedirCerrar(id: String?) {
        val doc = documentos.firstOrNull { it.id == id } ?: return
        if (doc.editado && doc.tieneContenido) {
            cerrando = doc
        } else {
            cerrarSinConfirmar(doc)
        }
    }

    fun cancelarCerrar() {
        cerrando = null
    }

    fun guardarYCerrar() {
        val doc = cerrando ?: return
        cerrando = null
        guardarDocumento(doc, preguntarRuta = doc.ruta == null) { ok ->
            if (ok) cerrarSinConfirmar(doc)
        }
    }

    fun descartarYCerrar() {
        val doc = cerrando ?: return
        cerrando = null
        vm.scope.launch(Dispatchers.IO) {
            AssetsSesionStore.archivarEnHistorial(doc.aGuardada())
        }
        cerrarSinConfirmar(doc)
        statusMessage = "Pestaña cerrada (copia archivada en Historial)."
    }

    private fun cerrarSinConfirmar(doc: DocumentoAsset) {
        val ids = documentos.map { it.id }
        val siguiente = vecinaTrasCerrarAsset(ids, doc.id, activaId)
        documentos.removeAll { it.id == doc.id }
        activaId = siguiente
        guardarSesionAhora()
    }

    // --- Historial de versiones ---

    fun abrirHistorial() {
        historialAbierto = true
        vm.scope.launch {
            historial = withContext(Dispatchers.IO) { AssetsSesionStore.listarHistorial() }
        }
    }

    fun cerrarHistorial() {
        historialAbierto = false
    }

    fun restaurarVersion(version: VersionHistorialAsset) {
        vm.scope.launch {
            val guardada = withContext(Dispatchers.IO) { AssetsSesionStore.leerVersionHistorial(version.archivo) }
            if (guardada == null) {
                errorMessage = "No se pudo leer la versión del historial."
                return@launch
            }
            val doc = AssetsSesionStore.aDocumento(
                guardada.copy(id = DocumentoAsset.nuevoId(), ruta = null, editado = true),
            )
            documentos.add(doc)
            activaId = doc.id
            historialAbierto = false
            statusMessage = "Restaurado '${doc.nombre}' en una pestaña nueva."
            guardarSesionAhora()
        }
    }

    // --- Abrir / Guardar / Guardar como ---

    /** Abre una imagen en una pestaña nueva (o activa la pestaña si ya estaba abierta). */
    fun abrirImagenEnPestania() {
        val elegida = elegirArchivo(guardar = false, titulo = "Abrir imagen en pestaña nueva") ?: return
        val norm = elegida.toAbsolutePath().normalize()
        documentos.firstOrNull { it.ruta == norm || it.origen == norm }?.let { existente ->
            activar(existente.id)
            statusMessage = "Ya estaba abierto en esta pestaña."
            return
        }
        val exe = assetsBinaryPath ?: run {
            sourceImagePath = norm
            statusMessage = "Imagen cargada como referencia (${norm.fileName}). Registrá FunshiAssets para editarla en pestaña."
            return
        }
        errorMessage = ""
        statusMessage = "Abriendo ${norm.fileName}…"
        vm.scope.launch {
            try {
                val (quant, targetSize) = withContext(Dispatchers.IO) {
                    Files.createDirectories(workDir)
                    val tmpOut = workDir.resolve("open_${DocumentoAsset.nuevoId()}.png")
                    val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
                    try {
                        val size = vm.config.assets.defaultSize.coerceIn(16, 64)
                        val q = client.quantizeImage(
                            inputPath = norm,
                            outputPng = tmpOut,
                            targetWidth = size,
                            targetHeight = size,
                            method = "nearest",
                            maxColors = 16,
                            includeGrid = false,
                            includePixelData = true,
                        )
                        q to size
                    } finally {
                        client.close()
                    }
                }
                val doc = DocumentoAsset(
                    id = DocumentoAsset.nuevoId(),
                    nombre = norm.fileName.toString(),
                    canvasSize = quant.width.coerceIn(8, 128).takeIf { it > 0 } ?: targetSize,
                    spriteType = PixelSpriteType.FREEFORM,
                    palettePreset = "personalizada",
                    palette = quant.palette.ifEmpty { DEFAULT_ENDESGA16 },
                    pixels = quant.pixelData.ifEmpty { emptyGrid(targetSize) },
                    ruta = if (norm.fileName.toString().endsWith(".png", ignoreCase = true)) norm else null,
                    origen = norm,
                    editado = false,
                )
                documentos.add(doc)
                activaId = doc.id
                selectedColorIndex = 0
                statusMessage = "Abierto ${doc.nombre} (${doc.canvasSize}×${doc.canvasSize})."
                guardarSesionAhora()
            } catch (e: Exception) {
                errorMessage = "No se pudo abrir la imagen: ${e.message}"
                statusMessage = ""
            }
        }
    }

    fun guardar() {
        val doc = activo ?: return
        guardarDocumento(doc, preguntarRuta = doc.ruta == null)
    }

    fun guardarComo() {
        val doc = activo ?: return
        guardarDocumento(doc, preguntarRuta = true)
    }

    private fun guardarDocumento(
        doc: DocumentoAsset,
        preguntarRuta: Boolean,
        onDone: (Boolean) -> Unit = {},
    ) {
        val destino = if (!preguntarRuta && doc.ruta != null) {
            doc.ruta!!
        } else {
            val sugerido = doc.nombre.let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
            elegirArchivo(guardar = true, titulo = "Guardar sprite PNG", nombreDefecto = sugerido, carpeta = doc.carpeta)
                ?: run { onDone(false); return }
        }
        val exe = assetsBinaryPath ?: run {
            errorMessage = "No se encontró FunshiAssets para exportar PNG."
            onDone(false)
            return
        }
        vm.scope.launch {
            errorMessage = ""
            try {
                withContext(Dispatchers.IO) {
                    val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
                    try {
                        client.renderCanvas(
                            outputPng = destino,
                            width = doc.canvasSize,
                            height = doc.canvasSize,
                            palette = doc.palette,
                            pixelData = doc.pixels,
                            includeGrid = false,
                            includePixelData = false,
                        )
                    } finally {
                        client.close()
                    }
                }
                val norm = destino.toAbsolutePath().normalize()
                doc.ruta = norm
                doc.origen = norm
                doc.nombre = norm.fileName.toString()
                doc.editado = false
                statusMessage = "Guardado en ${norm.fileName}."
                guardarSesionAhora()
                onDone(true)
            } catch (e: Exception) {
                errorMessage = "Error guardando PNG: ${e.message}"
                onDone(false)
            }
        }
    }

    // --- Edición sobre la pestaña activa ---

    fun paintPixel(x: Int, y: Int, recordUndo: Boolean = true) {
        val doc = activo ?: return
        if (doc.pintarPixel(x, y, selectedColorIndex, recordUndo)) {
            guardarSesionDiferido()
        }
    }

    fun undo() {
        if (activo?.deshacer() == true) guardarSesionDiferido()
    }

    fun redo() {
        if (activo?.rehacer() == true) guardarSesionDiferido()
    }

    fun cambiarTipo(tipo: PixelSpriteType) {
        val doc = activo ?: return
        doc.spriteType = tipo
        guardarSesionDiferido()
    }

    fun alejar() {
        val doc = activo ?: return
        doc.ajustarVista = false
        doc.zoom = (doc.zoom - 0.25f).coerceAtLeast(0.5f)
    }

    fun acercar() {
        val doc = activo ?: return
        doc.ajustarVista = false
        doc.zoom = (doc.zoom + 0.25f).coerceAtMost(2.0f)
    }

    fun ajustarAlLienzo() {
        val doc = activo ?: return
        doc.ajustarVista = true
        doc.zoom = 1f
    }

    fun loadPresetPalette(preset: String) {
        val doc = activo ?: return
        doc.palettePreset = preset
        val exe = assetsBinaryPath
        if (exe == null) {
            doc.palette = FALLBACK_PRESETS[preset] ?: DEFAULT_ENDESGA16
            selectedColorIndex = selectedColorIndex.coerceIn(-1, doc.palette.lastIndex)
            guardarSesionDiferido()
            return
        }
        vm.scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
                try {
                    client.getPresetPalette(preset).colors
                } catch (_: Exception) {
                    FALLBACK_PRESETS[preset] ?: DEFAULT_ENDESGA16
                } finally {
                    client.close()
                }
            }
            if (loaded.isNotEmpty()) {
                doc.palette = loaded
                selectedColorIndex = selectedColorIndex.coerceIn(-1, loaded.lastIndex)
                guardarSesionDiferido()
            }
        }
    }

    fun seleccionarImagenReferencia() {
        elegirArchivo(guardar = false, titulo = "Adjuntar imagen de referencia")?.let { path ->
            sourceImagePath = path.toAbsolutePath().normalize()
            statusMessage = "Referencia adjunta: ${path.fileName}."
            errorMessage = ""
        }
    }

    fun quitarImagenReferencia() {
        sourceImagePath = null
    }

    fun limpiarMensajes() {
        statusMessage = ""
        errorMessage = ""
    }

    fun extractPaletteFromSource() {
        val doc = activo ?: return
        val src = sourceImagePath ?: run {
            errorMessage = "Adjuntá una imagen de referencia para extraer su paleta."
            return
        }
        val exe = assetsBinaryPath ?: run {
            errorMessage = "No se encontró el binario FunshiAssets."
            return
        }
        vm.scope.launch {
            errorMessage = ""
            statusMessage = "Extrayendo paleta…"
            try {
                val pal = withContext(Dispatchers.IO) {
                    val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
                    try {
                        client.extractPalette(src, maxColors = 16).colors
                    } finally {
                        client.close()
                    }
                }
                if (pal.isNotEmpty()) {
                    doc.palette = pal
                    doc.palettePreset = "extraída"
                    selectedColorIndex = 0
                    statusMessage = "Paleta extraída (${pal.size} colores)."
                    guardarSesionDiferido()
                }
            } catch (e: Exception) {
                errorMessage = "No se pudo extraer la paleta: ${e.message}"
            }
        }
    }

    // --- Generación y refinado con IA ---

    fun generate() {
        if (running) return
        val doc = activo ?: nuevaPestania()
        val exe = assetsBinaryPath ?: run {
            errorMessage = "No se encontró FunshiAssets. Compilalo o registralo con `FunshiAssets --register`."
            return
        }
        if (mode != PixelGenerationMode.FROM_IMAGE && prompt.isBlank()) {
            errorMessage = "Escribí una descripción del sprite antes de generar."
            return
        }
        if (mode == PixelGenerationMode.FROM_IMAGE && sourceImagePath == null) {
            errorMessage = "Adjuntá una imagen de referencia para el modo Desde imagen."
            return
        }
        val needsLlm = mode == PixelGenerationMode.AGENT || mode == PixelGenerationMode.HYBRID
        val gw = vm.engine?.gateway
        if (needsLlm && gw == null) {
            errorMessage = "El motor LLM todavía no está listo. Esperá a que arranque o configurá una API."
            return
        }
        val needsDiff = mode == PixelGenerationMode.DIFFUSION || mode == PixelGenerationMode.HYBRID
        if (needsDiff && sdBinaryPath == null) {
            errorMessage = "Falta instalar stable-diffusion.cpp en 'Difusión SDXL'."
            return
        }

        errorMessage = ""
        licenseWarning = null
        stepLogs.clear()
        running = true
        statusMessage = "Generando…"
        if (doc.tieneContenido) {
            doc.guardarPasoDeshacer()
            val snapshot = doc.aGuardada()
            vm.scope.launch(Dispatchers.IO) { AssetsSesionStore.archivarEnHistorial(snapshot) }
        }

        activeJob = vm.scope.launch {
            val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
            try {
                val cfg = vm.config.assets.copy(useLcm = useLcm)
                val agent = gw?.let { PixelArtAgent(it, client) }
                val diff = if (needsDiff) DiffusionService(modelsRoot, client) else null
                val hw = withContext(Dispatchers.IO) {
                    runCatching { DetectorHardware(SistemaReal, Plataforma.actual()).detectar() }.getOrNull()
                }
                val pipeline = HybridPixelPipeline(
                    assets = client,
                    agent = agent,
                    diffusion = diff,
                    sdExecutable = sdBinaryPath,
                    config = cfg,
                    hardware = hw,
                )
                val vision = vm.config.llm.mode == LlmMode.REMOTE || vm.config.llm.hfMmproj.isNotBlank()
                val res = withContext(Dispatchers.IO) {
                    pipeline.execute(
                        HybridPipelineRequest(
                            mode = mode,
                            prompt = prompt,
                            width = doc.canvasSize,
                            height = doc.canvasSize,
                            palette = doc.palette,
                            spriteType = doc.spriteType,
                            sourceImagePath = sourceImagePath,
                            isometric = isometric,
                            removeBackground = removeBackground,
                            visionCapable = vision,
                            useNativeTools = vm.config.llm.mode == LlmMode.REMOTE,
                            workDir = workDir,
                        ),
                    ) { ev ->
                        withContext(Dispatchers.Main) { handleAgentEvent(doc, ev) }
                    }
                }
                doc.palette = res.palette
                if (res.pixels.isNotEmpty()) {
                    doc.aplicarPixeles(res.pixels, registrarDeshacer = false)
                }
                doc.session = res.session
                licenseWarning = res.licenseWarning
                statusMessage = "Generación completada (${doc.canvasSize}×${doc.canvasSize})."
                guardarSesionAhora()
            } catch (e: CancellationException) {
                statusMessage = "Generación cancelada."
            } catch (e: Exception) {
                errorMessage = e.message ?: "Error generando sprite."
                statusMessage = ""
            } finally {
                withContext(Dispatchers.IO) { client.close() }
                running = false
            }
        }
    }

    fun refineWithChat() {
        if (running) return
        val doc = activo ?: return
        val instruction = prompt.trim()
        if (instruction.isEmpty()) {
            errorMessage = "Escribí qué cambio querés aplicar sobre el sprite actual."
            return
        }
        val exe = assetsBinaryPath ?: run {
            errorMessage = "No se encontró FunshiAssets."
            return
        }
        val gw = vm.engine?.gateway ?: run {
            errorMessage = "El motor LLM no está listo."
            return
        }
        errorMessage = ""
        running = true
        statusMessage = "Refinando con IA…"
        doc.guardarPasoDeshacer()
        val snapshot = doc.aGuardada()
        vm.scope.launch(Dispatchers.IO) { AssetsSesionStore.archivarEnHistorial(snapshot) }

        activeJob = vm.scope.launch {
            val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
            try {
                val agent = PixelArtAgent(gw, client)
                val existing = doc.session
                val updated = withContext(Dispatchers.IO) {
                    if (existing != null) {
                        existing.currentPixels = doc.pixels
                        agent.refine(existing, instruction) { ev ->
                            withContext(Dispatchers.Main) { handleAgentEvent(doc, ev) }
                        }
                    } else {
                        agent.generate(
                            assets.agent.PixelAgentRequest(
                                prompt = instruction,
                                width = doc.canvasSize,
                                height = doc.canvasSize,
                                palette = doc.palette,
                                spriteType = doc.spriteType,
                                existingPixels = doc.pixels,
                                visionCapable = vm.config.llm.mode == LlmMode.REMOTE || vm.config.llm.hfMmproj.isNotBlank(),
                                useNativeTools = vm.config.llm.mode == LlmMode.REMOTE,
                                workDir = workDir,
                            ),
                        ) { ev ->
                            withContext(Dispatchers.Main) { handleAgentEvent(doc, ev) }
                        }
                    }
                }
                doc.session = updated
                if (updated.currentPixels.isNotEmpty()) {
                    doc.aplicarPixeles(updated.currentPixels, registrarDeshacer = false)
                }
                statusMessage = "Cambios aplicados sobre '${doc.nombre}'."
                guardarSesionAhora()
            } catch (e: CancellationException) {
                statusMessage = "Edición cancelada."
            } catch (e: Exception) {
                errorMessage = e.message ?: "Error refinando sprite."
            } finally {
                withContext(Dispatchers.IO) { client.close() }
                running = false
            }
        }
    }

    fun cancelGeneration() {
        activeJob?.cancel()
        activeJob = null
    }

    private fun handleAgentEvent(doc: DocumentoAsset, ev: PixelAgentEvent) {
        when (ev) {
            is PixelAgentEvent.Log -> stepLogs.add("[Paso ${ev.step}] ${ev.message}")
            is PixelAgentEvent.ToolCall -> stepLogs.add("[Paso ${ev.step}] ${ev.toolName}(${ev.summary})")
            is PixelAgentEvent.CanvasUpdated -> {
                if (ev.pixels.isNotEmpty()) doc.aplicarPixeles(ev.pixels, registrarDeshacer = false)
            }
            is PixelAgentEvent.Finished -> {
                if (ev.pixels.isNotEmpty()) doc.aplicarPixeles(ev.pixels, registrarDeshacer = false)
                stepLogs.add("[Listo] Finalizado en ${ev.step} pasos.")
            }
            is PixelAgentEvent.Error -> {
                errorMessage = ev.message
                stepLogs.add("[Error] ${ev.message}")
            }
        }
    }

    fun generateAutotiles() {
        val doc = activo ?: return
        val exe = assetsBinaryPath ?: run {
            errorMessage = "No se encontró FunshiAssets."
            return
        }
        vm.scope.launch {
            errorMessage = ""
            statusMessage = "Generando 16 variantes autotile…"
            try {
                val (sheet, jsonPath) = withContext(Dispatchers.IO) {
                    Files.createDirectories(workDir)
                    val basePng = workDir.resolve("autotile_${doc.id}_base.png")
                    val sheetOut = workDir.resolve("autotile_${doc.id}_sheet.png")
                    val jsonOut = workDir.resolve("autotile_${doc.id}_sheet.json")
                    val client = AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
                    try {
                        client.renderCanvas(
                            outputPng = basePng,
                            width = doc.canvasSize,
                            height = doc.canvasSize,
                            palette = doc.palette,
                            pixelData = doc.pixels,
                            includeGrid = false,
                            includePixelData = false,
                        )
                        client.generateAutotiles16(
                            tileBasePng = basePng,
                            spritesheetOut = sheetOut,
                            tilesetJsonOut = jsonOut,
                            name = doc.nombre.removeSuffix(".png"),
                        )
                        sheetOut to jsonOut
                    } finally {
                        client.close()
                    }
                }
                doc.autotileSheetPath = sheet
                doc.autotileJsonPath = jsonPath
                doc.vistaAutotile = true
                statusMessage = "16 variantes autotile + Tiled JSON generados."
            } catch (e: Exception) {
                errorMessage = "Error generando autotiles: ${e.message}"
            }
        }
    }

    fun exportToFunshiProject() {
        val doc = activo ?: return
        val project = selectedProject.trim()
        val relPath = exportRelPath.trim()
        if (project.isEmpty() || relPath.isEmpty()) {
            errorMessage = "Indicá el proyecto y la ruta destino relativa a src/."
            return
        }
        val tool = vm.tools.byName("mcp__funshi-engine__asset.pixel.render") ?: run {
            errorMessage = "Servidor MCP `funshi-engine` no conectado o sin herramienta asset.pixel.render."
            return
        }
        vm.scope.launch {
            errorMessage = ""
            statusMessage = "Exportando a $project/$relPath…"
            val args = buildJsonObject {
                put("project", project)
                put("path", relPath)
                put("width", doc.canvasSize)
                put("height", doc.canvasSize)
                putJsonArray("palette") { doc.palette.forEach { add(it) } }
                putJsonArray("pixelData") {
                    doc.pixels.forEach { row -> addJsonArray { row.forEach { add(it) } } }
                }
                put("includeGrid", false)
                put("includePixelData", false)
                put("overwrite", true)
            }
            val res = withContext(Dispatchers.IO) {
                tool.execute(args, ToolContext(chatId = "assets-studio", outputsDir = workDir))
            }
            if (res.ok) {
                statusMessage = "Exportado a proyecto $project ($relPath)."
            } else {
                errorMessage = "Error exportando vía MCP: ${res.render()}"
            }
        }
    }

    // --- Difusión SDXL ---

    fun installSdBinary() {
        if (sdBusy) return
        sdBusy = true
        sdProgress = "Instalando stable-diffusion.cpp…"
        errorMessage = ""
        vm.scope.launch {
            try {
                val exe = withContext(Dispatchers.IO) {
                    gestorSd.prepararArranque { p ->
                        vm.scope.launch { sdProgress = p.mensaje }
                    }
                }
                sdBinaryPath = exe
                sdProgress = "stable-diffusion.cpp listo."
            } catch (e: Exception) {
                errorMessage = "No se pudo instalar stable-diffusion.cpp: ${e.message}"
                sdProgress = ""
            } finally {
                sdBusy = false
            }
        }
    }

    fun downloadImagePreset(preset: ImageModelPreset) {
        if (sdBusy) return
        sdBusy = true
        sdProgress = "Descargando ${preset.name}…"
        errorMessage = ""
        vm.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val destDir = ImageModelCatalog.roleDir(modelsRoot, preset.role)
                    Files.createDirectories(destDir)
                    val dl = HuggingFaceDownloader(vm.config.llm.hfToken)
                    val downloaded = dl.ensureModel(preset.repoId, preset.remoteFile, destDir) { done, total ->
                        val pct = if (total > 0) ((done * 100) / total).toInt() else -1
                        vm.scope.launch {
                            sdProgress = if (pct >= 0) "${preset.name}: $pct%" else "${preset.name}: ${done / (1024 * 1024)} MB"
                        }
                    }
                    val target = destDir.resolve(preset.localFileName)
                    if (downloaded != target) {
                        Files.move(downloaded, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                installedPresets = installedPresets + preset.id
                sdProgress = "${preset.name} instalado."
            } catch (e: Exception) {
                errorMessage = "Error descargando ${preset.name}: ${e.message}"
                sdProgress = ""
            } finally {
                sdBusy = false
            }
        }
    }

    fun importExternalLora(file: Path) {
        vm.scope.launch {
            errorMessage = ""
            try {
                val meta = withContext(Dispatchers.IO) {
                    ImageModelCatalog.importExternalLora(file, modelsRoot, civitaiV11Notice = true)
                }
                vm.config = vm.config.copy(
                    assets = vm.config.assets.copy(sdLoraModel = meta.fileName),
                ).save()
                licenseWarning = if (!meta.commercialUseAllowed) {
                    "Importado ${meta.fileName} — ${meta.license}."
                } else null
                statusMessage = "LoRA importado: ${meta.fileName}."
            } catch (e: Exception) {
                errorMessage = "No se pudo importar LoRA: ${e.message}"
            }
        }
    }

    // --- Persistencia automática de sesión ---

    private fun snapshotSesion(): SesionAssetsGuardada = SesionAssetsGuardada(
        activa = activaId,
        pestanias = documentos.map { it.aGuardada() },
    )

    private fun guardarSesionAhora() {
        sesionJob?.cancel()
        val snap = snapshotSesion()
        vm.scope.launch(Dispatchers.IO) {
            runCatching { AssetsSesionStore.guardarSesion(snap) }
        }
    }

    private fun guardarSesionDiferido() {
        sesionJob?.cancel()
        sesionJob = vm.scope.launch {
            delay(350)
            val snap = snapshotSesion()
            withContext(Dispatchers.IO) {
                runCatching { AssetsSesionStore.guardarSesion(snap) }
            }
        }
    }

    companion object {
        val DEFAULT_ENDESGA16 = listOf(
            "#181425", "#262b44", "#3a4466", "#5a6988",
            "#8b9bb4", "#c0cbdc", "#ffffff", "#e43b44",
            "#f77622", "#feae34", "#fee761", "#63c74d",
            "#3e8948", "#0095e9", "#124e89", "#b55088",
        )

        private val FALLBACK_PRESETS = mapOf(
            "endesga16" to DEFAULT_ENDESGA16,
            "pico8" to listOf(
                "#000000", "#1d2b53", "#7e2553", "#008751",
                "#ab5236", "#5f574f", "#c2c3c7", "#fff1e8",
                "#ff004d", "#ffa300", "#ffec27", "#00e436",
                "#29adff", "#83769c", "#ff77a8", "#ffccaa",
            ),
            "gb4" to listOf("#0f380f", "#306230", "#8bac0f", "#9bbc0f"),
            "dungeon16" to listOf(
                "#141013", "#241d26", "#3b3242", "#595266",
                "#7d778a", "#a9a6b5", "#dedce6", "#3d2219",
                "#6b3d28", "#9c623c", "#cf945b", "#2d4c2b",
                "#4f7a38", "#8cb54e", "#a83232", "#e88a36",
            ),
            "terreno16" to listOf(
                "#1f1b18", "#3b2e25", "#5c4635", "#826449",
                "#a88765", "#cfb28c", "#244729", "#3c6e35",
                "#609944", "#8ec458", "#3e4752", "#636e7a",
                "#8f9ba6", "#c2ccd4", "#2b5b84", "#4d8fc2",
            ),
        )

        fun emptyGrid(size: Int): List<List<Int>> = List(size) { List(size) { -1 } }

        internal fun elegirArchivo(
            guardar: Boolean,
            titulo: String,
            nombreDefecto: String? = null,
            carpeta: Path? = null,
        ): Path? {
            val dialog = FileDialog(null as Frame?, titulo, if (guardar) FileDialog.SAVE else FileDialog.LOAD)
            if (carpeta != null && Files.isDirectory(carpeta)) dialog.directory = carpeta.toString()
            if (nombreDefecto != null) dialog.file = nombreDefecto
            dialog.isVisible = true
            val dir = dialog.directory ?: return null
            val file = dialog.file ?: return null
            return Path.of(dir, file)
        }
    }
}
