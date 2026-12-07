package app.uml

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chat.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import llm.config.ChatMessage
import llm.config.LlmMode
import uml.layout.Escena
import uml.layout.construirEscena
import uml.mermaid.ResultadoMermaid
import uml.mermaid.extraerMermaid
import uml.mermaid.parsear
import uml.model.UmlKind
import uml.plantuml.convertirPlantUml
import uml.render.SvgExporter
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDateTime
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/** Formatos de descarga del editor. */
enum class FormatoUml(val etiqueta: String, val extension: String) {
    MERMAID("Mermaid (.mmd)", "mmd"),
    MARKDOWN("Markdown (.md)", "md"),
    SVG("SVG (.svg)", "svg"),
    PNG("PNG (.png)", "png"),
}

/**
 * Estado de la pantalla UML (P10).
 *
 * El texto Mermaid es la fuente de verdad: cada cambio se parsea y, si el
 * diagrama es válido, se reconstruye la escena (la misma geometría que usan
 * la vista previa, el SVG y el PNG). Lo que la IA devuelve entra por el mismo
 * camino, así que siempre se puede corregir a mano antes de descargar.
 */
class UmlState(private val vm: ChatViewModel) {

    var codigo by mutableStateOf(PLANTILLAS.getValue(UmlKind.CLASES))
        private set
    var nombreArchivo by mutableStateOf("diagrama.mmd")
        private set
    var resultado by mutableStateOf(parsear(codigo))
        private set
    var escena by mutableStateOf(construirEscena(resultado.diagrama!!))
        private set
    var zoom by mutableStateOf(1f)
        private set
    var ajustar by mutableStateOf(true)
        private set
    var generando by mutableStateOf(false)
        private set
    var aviso by mutableStateOf("")
        private set
    var instruccion by mutableStateOf("")
    var editado by mutableStateOf(false)
        private set

    /** Archivos de contexto de la IA (en memoria: pueden ser privados). */
    var adjuntos by mutableStateOf(listOf<ArchivoContexto>())
        private set

    /** Versiones anteriores guardadas y si el diálogo está abierto. */
    var historial by mutableStateOf(listOf<VersionUml>())
        private set
    var historialAbierto by mutableStateOf(false)
        private set

    private var autoguardadoJob: Job? = null
    private var iniciado = false

    /** Carga el borrador anterior (si lo hay) y el pedido que venga del chat. */
    fun iniciar() {
        if (iniciado) return
        iniciado = true
        vm.scope.launch {
            val borrador = withContext(Dispatchers.IO) {
                runCatching { Files.readString(borradorMmd(), StandardCharsets.UTF_8) }.getOrNull()
            }
            if (!borrador.isNullOrBlank() && parsear(borrador).diagrama != null) {
                val nombre = withContext(Dispatchers.IO) {
                    runCatching { Files.readString(borradorNombre(), StandardCharsets.UTF_8) }.getOrNull()
                }?.trim()?.takeIf { it.isNotEmpty() }
                codigo = borrador.trim()
                nombreArchivo = nombre ?: "diagrama.mmd"
                editado = false
                reparsear()
                aviso = "Recuperé el último borrador."
            }
            cargarDesdeChat()
        }
    }

    /** Pedido del chat pendiente de cargar (se consume una sola vez). */
    fun cargarDesdeChat() {
        val solicitud = vm.umlSolicitud ?: return
        vm.umlSolicitud = null
        aplicar(solicitud, "diagrama-chat.mmd")
        aviso = "Diagrama recibido del chat."
    }

    fun cambiarTexto(texto: String) {
        codigo = texto
        editado = true
        reparsear()
        programarAutoguardado()
    }

    fun nuevo(kind: UmlKind) {
        aplicar(PLANTILLAS.getValue(kind), "diagrama-${kind.name.lowercase()}.mmd")
        aviso = ""
    }

    fun abrir() {
        val archivo = elegirParaAbrir() ?: return
        vm.scope.launch {
            val contenido = withContext(Dispatchers.IO) {
                runCatching { Files.readString(archivo.toPath(), StandardCharsets.UTF_8) }.getOrNull()
            }
            if (contenido == null) {
                aviso = "No pude leer ${archivo.name}."
                return@launch
            }
            val extension = archivo.extension.lowercase()
            val mermaid = when (extension) {
                "puml", "plantuml", "pu" -> convertirPlantUml(contenido).getOrElse { fallo ->
                    aviso = fallo.message ?: "No pude convertir el PlantUML."
                    return@launch
                }
                "md", "markdown" -> extraerMermaid(contenido)
                else -> contenido
            }
            if (mermaid == null) {
                aviso = "${archivo.name} no tiene un diagrama Mermaid reconocible."
                return@launch
            }
            aplicar(mermaid, archivo.name)
            aviso = "Abierto: ${archivo.name}"
        }
    }

    fun guardar() {
        val destino = elegirParaGuardar("Guardar diagrama Mermaid", nombreArchivo, "mmd") ?: return
        vm.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    destino.parentFile?.mkdirs()
                    Files.writeString(destino.toPath(), codigo, StandardCharsets.UTF_8)
                }.isSuccess
            }
            if (ok) {
                nombreArchivo = destino.name
                editado = false
                programarAutoguardado()
                aviso = "Guardado en ${destino.absolutePath}"
            } else {
                aviso = "No pude guardar en ${destino.absolutePath}."
            }
        }
    }

    fun descargar(formato: FormatoUml) {
        val sugerido = nombreArchivo.substringBeforeLast('.') + "." + formato.extension
        val destino = elegirParaGuardar("Descargar ${formato.etiqueta}", sugerido, formato.extension) ?: return
        vm.scope.launch {
            val contenido: ByteArray? = when (formato) {
                FormatoUml.MERMAID -> codigo.toByteArray(StandardCharsets.UTF_8)
                FormatoUml.MARKDOWN -> ("```mermaid\n$codigo\n```\n").toByteArray(StandardCharsets.UTF_8)
                FormatoUml.SVG -> SvgExporter.exportar(escena).toByteArray(StandardCharsets.UTF_8)
                FormatoUml.PNG -> withContext(Dispatchers.Main) {
                    runCatching { renderPng(escena) }.getOrNull()
                }
            }
            if (contenido == null) {
                aviso = "No pude generar el archivo ${formato.etiqueta}."
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    destino.parentFile?.mkdirs()
                    Files.write(destino.toPath(), contenido)
                }.isSuccess
            }
            aviso = if (ok) {
                "Descargado: ${destino.absolutePath}"
            } else {
                "No pude escribir ${destino.absolutePath}."
            }
        }
    }

    /** Pide a la IA un diagrama nuevo a partir de una descripción. */
    fun generar() {
        val pedido = instruccion.trim()
        if (pedido.isEmpty()) {
            aviso = "Escribí qué diagrama querés generar."
            return
        }
        pedirAI(
            sistema = INSTRUCCION_SISTEMA,
            cuerpo = bloqueContexto() +
                "Pedido del usuario: $pedido\n\n" +
                "Devolvé sólo el bloque Mermaid (sin explicación).",
            exito = "Diagrama generado por la IA.",
        )
    }

    /** Pide a la IA que corrija o mejore el diagrama actual. */
    fun corregir() {
        val actual = codigo.trim()
        if (actual.isEmpty()) {
            aviso = "No hay ningún diagrama para corregir."
            return
        }
        val problemas = resultado.errores.joinToString("\n") { "línea ${it.linea}: ${it.mensaje}" }
        val pedido = instruccion.trim().ifBlank { "Corregí errores de diseño y mejorá la claridad." }
        pedirAI(
            sistema = INSTRUCCION_SISTEMA,
            cuerpo = bloqueContexto() +
                "Pedido del usuario: $pedido\n\n" +
                (if (problemas.isBlank()) "" else "Errores detectados:\n$problemas\n\n") +
                "Diagrama actual:\n```mermaid\n$actual\n```\n\n" +
                "Devolvé sólo el bloque Mermaid corregido (sin explicación).",
            exito = "El diagrama se actualizó con la propuesta de la IA.",
        )
    }

    // -----------------------------------------------------------------------
    // Contexto de la IA
    // -----------------------------------------------------------------------

    /** Adjunta archivos y carpetas elegidos (P16: una carpeta se recorre entera). */
    fun agregarContexto() {
        val elegidos = elegirContexto() ?: return
        vm.scope.launch {
            val (nuevos, descartados) = withContext(Dispatchers.IO) { leerContexto(elegidos, adjuntos) }
            if (nuevos.isEmpty()) {
                aviso = if (descartados > 0) {
                    "No entró ningún archivo: el contexto ya está lleno."
                } else {
                    "No encontré archivos de código o diagramas para adjuntar."
                }
                return@launch
            }
            val (listos, avisos) = prepararContexto((adjuntos + nuevos).distinctBy { it.clave })
            adjuntos = listos
            val bytes = bytesDe(listos)
            aviso = buildString {
                append("Contexto: ${listos.size} archivo(s), ${(bytes + 1023) / 1024} KB.")
                if (descartados > 0) append(" Quedaron afuera $descartados archivo(s) por el tope.")
                if (avisos.isNotEmpty()) append(" ").append(avisos.joinToString(" "))
                if (vm.config.llm.mode == LlmMode.LOCAL && bytes > BYTES_AVISO_LOCAL) {
                    append(" El modelo local admite unos ${BYTES_AVISO_LOCAL / 1024} KB de contexto: puede que no entre todo.")
                }
            }
        }
    }

    /** Quita un chip: un archivo suelto o toda una carpeta. */
    fun quitarContexto(grupo: String) {
        adjuntos = adjuntos.filterNot { it.grupo == grupo }
    }

    /** Lee lo elegido respetando lo que ya hay adjunto; devuelve lo leído y cuántos no entraron. */
    private fun leerContexto(elegidos: List<File>, previos: List<ArchivoContexto>): Pair<List<ArchivoContexto>, Int> {
        val claves = previos.map { it.clave }.toMutableSet()
        var cupoArchivos = MAX_ARCHIVOS_CONTEXTO - previos.size
        var cupoBytes = MAX_BYTES_CONTEXTO - bytesDe(previos)
        var descartados = 0
        val leidos = mutableListOf<ArchivoContexto>()

        fun leer(ruta: java.nio.file.Path): String? = runCatching {
            Files.newInputStream(ruta).use { String(it.readNBytes(MAX_BYTES_ARCHIVO + 1), StandardCharsets.UTF_8) }
        }.getOrNull()

        for (f in elegidos) {
            val ruta = f.toPath().toAbsolutePath().normalize()
            if (Files.isDirectory(ruta)) {
                val candidatos = runCatching { recorrerCarpeta(ruta) }.getOrDefault(emptyList())
                    .filter { it.ruta.toString() !in claves }
                val (entran, afuera) = elegirDeCarpeta(candidatos, cupoArchivos.coerceAtLeast(0), cupoBytes.coerceAtLeast(0))
                descartados += afuera
                val raiz = ruta.fileName?.toString() ?: ruta.toString()
                for (c in entran) {
                    val texto = leer(c.ruta) ?: continue
                    leidos += ArchivoContexto(
                        nombre = "$raiz/${c.relativa}",
                        contenido = texto,
                        grupo = ruta.toString(),
                        clave = c.ruta.toString(),
                        carpeta = true,
                    )
                    claves += c.ruta.toString()
                    cupoArchivos--
                    cupoBytes -= minOf(c.bytes, MAX_BYTES_ARCHIVO.toLong()).toInt()
                }
            } else {
                if (ruta.toString() in claves) continue
                if (cupoArchivos <= 0) {
                    descartados++
                    continue
                }
                val texto = leer(ruta) ?: continue
                leidos += ArchivoContexto(f.name, texto, grupo = ruta.toString(), clave = ruta.toString())
                claves += ruta.toString()
                cupoArchivos--
                cupoBytes -= minOf(texto.toByteArray(StandardCharsets.UTF_8).size, MAX_BYTES_ARCHIVO)
            }
        }
        return leidos to descartados
    }

    // -----------------------------------------------------------------------
    // Historial de versiones
    // -----------------------------------------------------------------------

    fun abrirHistorial() {
        vm.scope.launch {
            historial = withContext(Dispatchers.IO) { listarHistorial(historialDir()) }
            historialAbierto = true
        }
    }

    fun cerrarHistorial() {
        historialAbierto = false
    }

    fun restaurar(version: VersionUml) {
        vm.scope.launch {
            val texto = withContext(Dispatchers.IO) {
                runCatching { Files.readString(version.archivo, StandardCharsets.UTF_8) }.getOrNull()
            }
            if (texto.isNullOrBlank()) {
                aviso = "No pude leer la versión de ${version.fecha}."
                return@launch
            }
            historialAbierto = false
            aplicar(texto, "restaurado-${version.archivo.fileName}")
            aviso = "Restaurada la versión de ${version.fecha}."
        }
    }

    fun acercar() {
        ajustar = false
        zoom = (zoom * 1.2f).coerceIn(0.2f, 4f)
    }

    fun alejar() {
        ajustar = false
        zoom = (zoom / 1.2f).coerceIn(0.2f, 4f)
    }

    /** Zoom absoluto pedido desde la vista previa (rueda del mouse). */
    fun fijarZoom(nuevo: Float) {
        ajustar = false
        zoom = nuevo.coerceIn(0.2f, 4f)
    }

    fun ajustarVista() {
        ajustar = true
    }

    fun limpiarAviso() {
        aviso = ""
    }

    // -----------------------------------------------------------------------

    private fun aplicar(texto: String, nombre: String, archivar: Boolean = true) {
        if (archivar && codigo.isNotBlank() && codigo.trim() != texto.trim()) {
            val previo = codigo
            vm.scope.launch(Dispatchers.IO) { runCatching { archivarVersion(previo) } }
        }
        codigo = texto.trim()
        nombreArchivo = nombre
        editado = false
        zoom = 1f
        ajustar = true
        reparsear()
        programarAutoguardado()
    }

    /** Archiva el texto en `historial/` y poda las versiones viejas. */
    private fun archivarVersion(texto: String) {
        val dir = historialDir()
        Files.createDirectories(dir)
        var destino = dir.resolve(nombreVersion(LocalDateTime.now(), texto))
        var n = 2
        while (Files.exists(destino)) {
            destino = dir.resolve(
                destino.fileName.toString().removeSuffix(".mmd") + "-$n.mmd",
            )
            n++
        }
        Files.writeString(destino, texto, StandardCharsets.UTF_8)
        podarHistorial(dir)
    }

    /** Autoguardado con debounce: escribir en cada tecla saturaría el disco. */
    private fun programarAutoguardado() {
        autoguardadoJob?.cancel()
        autoguardadoJob = vm.scope.launch {
            delay(700)
            withContext(Dispatchers.IO) {
                runCatching {
                    Files.createDirectories(umlDir())
                    Files.writeString(borradorMmd(), codigo, StandardCharsets.UTF_8)
                    Files.writeString(borradorNombre(), nombreArchivo, StandardCharsets.UTF_8)
                }
            }
        }
    }

    private fun bloqueContexto(): String =
        if (adjuntos.isEmpty()) "" else armarContexto(adjuntos) + "\n\n"

    private fun reparsear() {
        val nuevo = parsear(codigo)
        resultado = nuevo
        nuevo.diagrama?.let { escena = construirEscena(it) }
    }

    private fun pedirAI(sistema: String, cuerpo: String, exito: String) {
        if (generando) return
        val gateway = vm.engine?.gateway
        if (gateway == null || !vm.ready) {
            aviso = "El motor todavía no está listo. Probá de nuevo cuando termine de cargar."
            return
        }
        generando = true
        aviso = "Consultando al modelo…"
        vm.scope.launch {
            val respuesta = withTimeoutOrNull(TIEMPO_AI_MS) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        gateway.chat(
                            listOf(
                                ChatMessage("system", sistema),
                                ChatMessage("user", cuerpo),
                            ),
                        )
                    }
                }.getOrNull()
            }
            generando = false
            if (respuesta.isNullOrBlank()) {
                aviso = "La IA no respondió a tiempo. El diagrama actual no se tocó."
                return@launch
            }
            val mermaid = extraerMermaid(respuesta)
            if (mermaid == null) {
                aviso = "La IA no devolvió un diagrama Mermaid válido. El diagrama actual no se tocó."
                return@launch
            }
            val chequeo: ResultadoMermaid = parsear(mermaid)
            if (chequeo.diagrama == null) {
                aviso = "La propuesta de la IA no se pudo interpretar. El diagrama actual no se tocó."
                return@launch
            }
            aplicar(mermaid, nombreArchivo)
            aviso = if (chequeo.avisos.isEmpty()) exito else "$exito (${chequeo.avisos.size} aviso(s))"
        }
    }

    /**
     * Chooser que muestra carpetas y archivos ocultos (.local, .config…): por
     * defecto Swing los esconde y no se podía llegar a diagramas guardados ahí.
     */
    private fun nuevoChooser(): JFileChooser = JFileChooser().apply { isFileHidingEnabled = false }

    private fun elegirParaAbrir(): File? {
        val chooser = nuevoChooser()
        chooser.dialogTitle = "Abrir diagrama"
        chooser.fileFilter = FileNameExtensionFilter(
            "Diagramas (Mermaid, PlantUML, Markdown)",
            "mmd", "mermaid", "md", "markdown", "puml", "plantuml", "pu", "txt",
        )
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    private fun elegirContexto(): List<File>? {
        val chooser = nuevoChooser()
        chooser.dialogTitle = "Contexto: archivos o carpetas (código y diagramas existentes)"
        chooser.fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES
        chooser.isMultiSelectionEnabled = true
        chooser.fileFilter = FileNameExtensionFilter(
            "Código y diagramas",
            *EXTENSIONES_CONTEXTO.toTypedArray(),
        )
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return null
        return chooser.selectedFiles?.toList()?.takeIf { it.isNotEmpty() }
    }

    private fun elegirParaGuardar(titulo: String, nombre: String, extension: String): File? {
        val chooser = nuevoChooser()
        chooser.dialogTitle = titulo
        chooser.selectedFile = File(nombre)
        chooser.fileFilter = FileNameExtensionFilter("Archivo *.$extension", extension)
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null
        val elegido = chooser.selectedFile
        return if (elegido.extension.equals(extension, ignoreCase = true)) {
            elegido
        } else {
            File(elegido.parentFile, "${elegido.name}.$extension")
        }
    }

    companion object {
        private const val TIEMPO_AI_MS = 120_000L

        private const val INSTRUCCION_SISTEMA =
            "Sos un experto en UML y Mermaid. Respondés SIEMPRE con un único bloque " +
                "```mermaid … ``` que empiece con classDiagram, sequenceDiagram, " +
                "stateDiagram-v2 o flowchart. No agregás texto fuera del bloque. " +
                "Si el pedido trae archivos de contexto, usalos para respetar nombres, " +
                "clases, funciones y convenciones existentes; no inventes API que no aparezca."

        internal val PLANTILLAS = mapOf(
            UmlKind.CLASES to """
                classDiagram
                    class Vehiculo {
                        <<abstract>>
                        +String patente
                        +arrancar()
                    }
                    class Auto {
                        +int puertas
                        +abrirBaul()
                    }
                    Vehiculo <|-- Auto
            """.trimIndent(),
            UmlKind.SECUENCIA to """
                sequenceDiagram
                    actor Usuario
                    participant App
                    participant Servidor
                    Usuario->>App: abre el chat
                    App->>Servidor: pide respuesta
                    Servidor-->>App: respuesta
                    App-->>Usuario: muestra el texto
            """.trimIndent(),
            UmlKind.ESTADOS to """
                stateDiagram-v2
                    [*] --> Inactivo
                    Inactivo --> Activo : iniciar
                    Activo --> Inactivo : detener
                    Activo --> [*]
            """.trimIndent(),
            UmlKind.FLUJO to """
                flowchart TD
                    A[Inicio] --> B{¿Hay datos?}
                    B -->|sí| C[Procesar]
                    B -->|no| D[Esperar]
                    C --> E[Fin]
            """.trimIndent(),
        )
    }
}
