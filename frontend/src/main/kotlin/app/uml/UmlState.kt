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
import uml.mermaid.ResultadoMermaid
import uml.mermaid.extraerMermaid
import uml.mermaid.parsear
import uml.model.UmlKind
import uml.plantuml.convertirPlantUml
import uml.render.SvgExporter
import java.awt.BorderLayout
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JFileChooser
import javax.swing.JPanel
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

    /**
     * Pestañas abiertas (P16), en orden, y la activa. Se pueden cerrar todas:
     * entonces [activo] es null y la pantalla ofrece crear o abrir uno.
     */
    var documentos by mutableStateOf(listOf(plantilla(UmlKind.CLASES, "diagrama.mmd")))
        private set
    var activaId by mutableStateOf<String?>(documentos.first().id)
        private set
    val activo: DocumentoUml? get() = documentos.firstOrNull { it.id == activaId } ?: documentos.firstOrNull()

    // Atajos al documento activo (valores neutros si no hay ninguno abierto).
    val codigo: String get() = activo?.codigo.orEmpty()
    val nombreArchivo: String get() = activo?.nombre.orEmpty()
    val resultado: ResultadoMermaid get() = activo?.resultado ?: RESULTADO_VACIO
    val escena: Escena get() = activo?.escena ?: DocumentoUml.ESCENA_VACIA
    val zoom: Float get() = activo?.zoom ?: 1f
    val ajustar: Boolean get() = activo?.ajustar ?: true
    val editado: Boolean get() = activo?.editado ?: false

    var generando by mutableStateOf(false)
        private set
    var aviso by mutableStateOf("")
        private set
    var instruccion by mutableStateOf("")

    /** Archivos de contexto de la IA (en memoria: pueden ser privados). */
    var adjuntos by mutableStateOf(listOf<ArchivoContexto>())
        private set

    /** Todo lo elegible de cada carpeta adjunta (clave = grupo del chip), para el panel (P17). */
    private var carpetasContexto = mapOf<String, CarpetaContexto>()

    /** Panel para elegir qué archivos de una carpeta entran al contexto (doble clic en su chip). */
    var panelCarpeta by mutableStateOf<PanelCarpeta?>(null)
        private set

    /** Versiones anteriores guardadas y si el diálogo está abierto. */
    var historial by mutableStateOf(listOf<VersionUml>())
        private set
    var historialAbierto by mutableStateOf(false)
        private set

    /** Pestaña con cambios sin guardar que se pidió cerrar (abre la confirmación). */
    var cerrando by mutableStateOf<DocumentoUml?>(null)
        private set

    private var autoguardadoJob: Job? = null
    private var iniciado = false

    /** Restaura las pestañas de la sesión anterior y el pedido que venga del chat. */
    fun iniciar() {
        if (iniciado) return
        iniciado = true
        vm.scope.launch {
            val previa = withContext(Dispatchers.IO) {
                runCatching {
                    cargarSesion(sesionDir()) ?: migrarBorrador(umlDir(), sesionDir(), DocumentoUml::nuevoId)
                }.getOrNull()
            }
            if (previa != null) {
                // Una sesión sin pestañas es válida: el usuario cerró todas.
                val (sesion, textos) = previa
                documentos = sesion.pestanias.map { p ->
                    DocumentoUml(
                        id = p.id,
                        codigo = textos[p.id].orEmpty(),
                        nombre = p.nombre,
                        ruta = p.ruta?.let { runCatching { Path.of(it) }.getOrNull() },
                        origen = p.origen?.let { runCatching { Path.of(it) }.getOrNull() },
                        editado = p.editado,
                    )
                }
                activaId = sesion.activa ?: documentos.firstOrNull()?.id
                aviso = when (documentos.size) {
                    0 -> ""
                    1 -> "Recuperé el último diagrama."
                    else -> "Recuperé ${documentos.size} pestañas."
                }
            }
            cargarDesdeChat()
        }
    }

    /** Pedido del chat pendiente de cargar (se consume una sola vez): va a una pestaña nueva. */
    fun cargarDesdeChat() {
        val solicitud = vm.umlSolicitud ?: return
        vm.umlSolicitud = null
        abrirPestania(DocumentoUml(DocumentoUml.nuevoId(), solicitud, "diagrama-chat.mmd", editado = true))
        aviso = "Diagrama recibido del chat."
    }

    fun cambiarTexto(texto: String) {
        val doc = activo ?: return
        doc.editar(texto, System.currentTimeMillis())
        doc.editado = true
        programarAutoguardado()
    }

    /** Ctrl+Z: cada pestaña tiene su propio historial (también deshace a la IA). */
    fun deshacer() {
        val doc = activo ?: return
        if (doc.deshacer()) {
            doc.editado = true
            programarAutoguardado()
        }
    }

    /** Ctrl+Y o Ctrl+Shift+Z. */
    fun rehacer() {
        val doc = activo ?: return
        if (doc.rehacer()) {
            doc.editado = true
            programarAutoguardado()
        }
    }

    // -----------------------------------------------------------------------
    // Pestañas
    // -----------------------------------------------------------------------

    fun nuevo(kind: UmlKind) {
        abrirPestania(plantilla(kind, "diagrama-${kind.name.lowercase()}.mmd"))
        aviso = ""
    }

    fun activar(id: String) {
        if (documentos.none { it.id == id }) return
        activaId = id
        programarAutoguardado()
    }

    /** Ctrl+Tab (+1) y Ctrl+Shift+Tab (-1). */
    fun pestaniaSiguiente(paso: Int) {
        val actual = activaId ?: return
        pestaniaVecina(documentos.map { it.id }, actual, paso)?.let(::activar)
    }

    /** Cierra la pestaña; si tiene cambios sin guardar, primero pregunta. */
    fun pedirCerrar(id: String?) {
        val doc = documentos.firstOrNull { it.id == id } ?: return
        if (doc.editado && doc.codigo.isNotBlank()) cerrando = doc else cerrar(doc)
    }

    fun cancelarCerrar() {
        cerrando = null
    }

    /** Cierra sin guardar; el texto queda en el historial por si acaso. */
    fun descartarYCerrar() {
        val doc = cerrando ?: return
        cerrando = null
        val texto = doc.codigo
        if (texto.isNotBlank()) vm.scope.launch(Dispatchers.IO) { runCatching { archivarVersion(texto) } }
        cerrar(doc)
        aviso = "Cerré ${doc.nombre}; el texto quedó en el historial."
    }

    fun guardarYCerrar() {
        val doc = cerrando ?: return
        cerrando = null
        vm.scope.launch { if (guardarDocumento(doc, preguntar = false)) cerrar(doc) }
    }

    private fun cerrar(doc: DocumentoUml) {
        activaId = vecinaTrasCerrar(documentos.map { it.id }, doc.id, activaId ?: doc.id)
        documentos = documentos.filterNot { it.id == doc.id }
        programarAutoguardado()
    }

    private fun abrirPestania(doc: DocumentoUml) {
        documentos = documentos + doc
        activaId = doc.id
        programarAutoguardado()
    }

    // -----------------------------------------------------------------------
    // Archivos
    // -----------------------------------------------------------------------

    /**
     * Abre diagramas y carpetas, cada diagrama en su pestaña; uno ya abierto
     * sólo se activa. De una carpeta se saltean en silencio los archivos sin
     * diagrama (un README sin bloque Mermaid, un .txt cualquiera).
     */
    fun abrir() {
        val elegidos = elegirParaAbrir() ?: return
        vm.scope.launch {
            val (archivos, sobrantes) = withContext(Dispatchers.IO) {
                expandirParaAbrir(elegidos.map { it.toPath() })
            }
            val abiertos = mutableListOf<String>()
            val fallos = mutableListOf<String>()
            var sinDiagrama = 0
            var afuera = sobrantes
            var nuevas = 0
            var ultimo: String? = null
            for ((ruta, desdeCarpeta) in archivos) {
                val archivo = ruta.toFile()
                val yaAbierto = documentos.firstOrNull { it.origen == ruta || it.ruta == ruta }
                if (yaAbierto != null) {
                    ultimo = yaAbierto.id
                    abiertos += archivo.name
                    continue
                }
                if (nuevas >= MAX_PESTANIAS_POR_VEZ) {
                    afuera++
                    continue
                }
                fun fallo(motivo: String) {
                    if (desdeCarpeta) sinDiagrama++ else fallos += "${archivo.name} ($motivo)"
                }
                val contenido = withContext(Dispatchers.IO) {
                    runCatching { Files.readString(ruta, StandardCharsets.UTF_8) }.getOrNull()
                }
                if (contenido == null) {
                    fallo("no se pudo leer")
                    continue
                }
                val mermaid = when (archivo.extension.lowercase()) {
                    "puml", "plantuml", "pu" -> convertirPlantUml(contenido).getOrElse { error ->
                        fallo(error.message ?: "PlantUML no convertible")
                        continue
                    }
                    "md", "markdown" -> extraerMermaid(contenido)
                    else -> contenido
                }
                if (mermaid == null || (desdeCarpeta && parsear(mermaid).diagrama == null)) {
                    fallo("sin diagrama Mermaid")
                    continue
                }
                // PlantUML y Markdown no se reescriben: "Guardar" pregunta dónde dejar el .mmd.
                val directo = reescribible(ruta)
                val doc = DocumentoUml(
                    id = DocumentoUml.nuevoId(),
                    codigo = mermaid,
                    nombre = if (directo) archivo.name else archivo.nameWithoutExtension + ".mmd",
                    ruta = if (directo) ruta else null,
                    origen = ruta,
                )
                documentos = documentos + doc
                ultimo = doc.id
                abiertos += archivo.name
                nuevas++
            }
            ultimo?.let { activaId = it }
            programarAutoguardado()
            aviso = avisoAlAbrir(abiertos, fallos, sinDiagrama, afuera)
        }
    }

    /** Escribe en el archivo de la pestaña; si no tiene uno, pregunta dónde. */
    fun guardar() {
        val doc = activo ?: return
        vm.scope.launch { guardarDocumento(doc, preguntar = false) }
    }

    fun guardarComo() {
        val doc = activo ?: return
        vm.scope.launch { guardarDocumento(doc, preguntar = true) }
    }

    private suspend fun guardarDocumento(doc: DocumentoUml, preguntar: Boolean): Boolean {
        val destino = doc.ruta?.takeIf { !preguntar }?.toFile()
            ?: elegirParaGuardar("Guardar diagrama Mermaid", doc.nombre, "mmd", doc.carpeta)
            ?: return false
        val texto = doc.codigo
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                destino.parentFile?.mkdirs()
                Files.writeString(destino.toPath(), texto, StandardCharsets.UTF_8)
            }.isSuccess
        }
        if (ok) {
            val ruta = destino.toPath().toAbsolutePath().normalize()
            doc.ruta = ruta
            doc.origen = ruta
            doc.nombre = destino.name
            if (doc.codigo == texto) doc.editado = false
            programarAutoguardado()
            aviso = "Guardado en ${destino.absolutePath}"
        } else {
            aviso = "No pude guardar en ${destino.absolutePath}."
        }
        return ok
    }

    fun descargar(formato: FormatoUml) {
        val doc = activo ?: return
        val codigo = doc.codigo
        val escena = doc.escena
        val sugerido = doc.nombre.substringBeforeLast('.') + "." + formato.extension
        val destino = elegirParaGuardar("Descargar ${formato.etiqueta}", sugerido, formato.extension, doc.carpeta)
            ?: return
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
            val lectura = withContext(Dispatchers.IO) { leerContexto(elegidos, adjuntos) }
            carpetasContexto = carpetasContexto + lectura.carpetas
            if (lectura.leidos.isEmpty()) {
                aviso = if (lectura.descartados > 0) {
                    "No entró ningún archivo: el contexto ya está lleno."
                } else {
                    "No encontré archivos de código o diagramas para adjuntar."
                }
                return@launch
            }
            val (listos, avisos) = prepararContexto((adjuntos + lectura.leidos).distinctBy { it.clave })
            adjuntos = listos
            // Una carpeta que no entró entera abre el panel con todo marcado: se
            // elige a mano qué sacar, o se trunca y queda lo que ya se cargó. El
            // panel ya muestra el tope y la marca del modelo local: abajo no se
            // repite la alerta.
            val incompleta = lectura.incompletas.firstOrNull { grupo -> listos.any { it.grupo == grupo } }
            if (incompleta != null) {
                aviso = ""
                abrirPanelCarpeta(incompleta, todoMarcado = true)
            } else {
                aviso = avisoContexto(listos, lectura.descartados, avisos)
            }
        }
    }

    private fun avisoContexto(listos: List<ArchivoContexto>, descartados: Int, avisos: List<String>): String {
        val bytes = bytesDe(listos)
        return buildString {
            append("Contexto: ${listos.size} archivo(s), ${(bytes + 1023) / 1024} KB.")
            if (descartados > 0) append(" Quedaron afuera $descartados archivo(s) por el tope.")
            if (avisos.isNotEmpty()) append(" ").append(avisos.joinToString(" "))
            if (vm.config.llm.mode == LlmMode.LOCAL && bytes > BYTES_AVISO_LOCAL) {
                append(" El modelo local admite unos ${BYTES_AVISO_LOCAL / 1024} KB de contexto: puede que no entre todo.")
            }
        }
    }

    /** Quita un chip: un archivo suelto o toda una carpeta. */
    fun quitarContexto(grupo: String) {
        adjuntos = adjuntos.filterNot { it.grupo == grupo }
        carpetasContexto = carpetasContexto - grupo
        if (panelCarpeta?.grupo == grupo) panelCarpeta = null
    }

    /**
     * Abre el panel de una carpeta adjunta. Con [todoMarcado] arranca con todo
     * lo elegible marcado (recién agregada y no entró); si no, con lo que hoy
     * está en el contexto.
     */
    fun abrirPanelCarpeta(grupo: String, todoMarcado: Boolean = false) {
        val carpeta = carpetasContexto[grupo] ?: return
        val otros = adjuntos.filterNot { it.grupo == grupo }
        val clavesOtros = otros.map { it.clave }.toSet()
        val candidatos = carpeta.candidatos.filter { it.ruta.toString() !in clavesOtros }
        val actuales = adjuntos.filter { it.grupo == grupo }.map { it.clave }.toSet()
        val marcados = candidatos
            .filter { todoMarcado || it.ruta.toString() in actuales }
            .map { it.relativa }
            .toSet()
        val otrosBytes = bytesDe(otros).toLong()
        panelCarpeta = PanelCarpeta(
            grupo = grupo,
            raiz = carpeta.raiz,
            candidatos = candidatos,
            marcadosIniciales = marcados,
            cupoArchivos = MAX_ARCHIVOS_CONTEXTO - otros.size,
            cupoBytes = MAX_BYTES_CONTEXTO - otrosBytes,
            otrosBytes = otrosBytes,
            local = vm.config.llm.mode == LlmMode.LOCAL,
            recienAgregada = todoMarcado,
        )
    }

    /**
     * Cancelar: queda lo que ya estaba cargado. Si el panel se abrió solo al
     * agregar la carpeta, eso es la selección automática: se avisa que quedó
     * truncada.
     */
    fun cerrarPanelCarpeta() {
        val panel = panelCarpeta ?: return
        panelCarpeta = null
        if (panel.recienAgregada) {
            val cargados = adjuntos.filter { it.grupo == panel.grupo }
            aviso = avisoCarpeta(panel, cargados.size, bytesDe(cargados).toLong())
        }
    }

    /** "Contexto truncado" si de la carpeta quedó afuera algo; si no, que entró completa. */
    private fun avisoCarpeta(panel: PanelCarpeta, archivos: Int, bytes: Long): String {
        val nombre = "${panel.nombreRaiz}/"
        val tamanio = "${(bytes + 1023) / 1024} KB"
        return when {
            archivos == 0 -> "Quité $nombre del contexto."
            archivos < panel.candidatos.size ->
                "Contexto truncado: $nombre quedó con $archivos de ${panel.candidatos.size} archivos ($tamanio)."
            else -> "Contexto: $nombre completa, $archivos archivo(s) ($tamanio)."
        }
    }

    /** Carga lo marcado en el panel (sólo si entra) en lugar de lo que había de esa carpeta. */
    fun aplicarPanelCarpeta() {
        val panel = panelCarpeta ?: return
        if (!panel.entra) return
        panelCarpeta = null
        vm.scope.launch {
            val raiz = panel.raiz.fileName?.toString() ?: panel.raiz.toString()
            val leidos = withContext(Dispatchers.IO) {
                panel.candidatos.filter { it.relativa in panel.marcados }.mapNotNull { c ->
                    leerParaContexto(c.ruta)?.let { texto ->
                        ArchivoContexto(
                            nombre = "$raiz/${c.relativa}",
                            contenido = texto,
                            grupo = panel.grupo,
                            clave = c.ruta.toString(),
                            carpeta = true,
                        )
                    }
                }
            }
            // La carpeta conserva su lugar en la fila de chips.
            val lugar = adjuntos.indexOfFirst { it.grupo == panel.grupo }.let { if (it < 0) adjuntos.size else it }
            val sin = adjuntos.filterNot { it.grupo == panel.grupo }
            // Los recortes por archivo ya se ven en el panel ("se corta en 32 KB").
            val (listos, _) = prepararContexto(sin.take(lugar) + leidos + sin.drop(lugar))
            adjuntos = listos
            if (leidos.isEmpty()) carpetasContexto = carpetasContexto - panel.grupo
            val cargados = listos.filter { it.grupo == panel.grupo }
            aviso = avisoCarpeta(panel, cargados.size, bytesDe(cargados).toLong())
        }
    }

    /** Lo leído del chooser: archivos nuevos, cuántos no entraron y las carpetas recorridas. */
    private class LecturaContexto(
        val leidos: List<ArchivoContexto>,
        val descartados: Int,
        val carpetas: Map<String, CarpetaContexto>,
        val incompletas: List<String>,
    )

    /** Lee lo elegido respetando lo que ya hay adjunto. */
    private fun leerContexto(elegidos: List<File>, previos: List<ArchivoContexto>): LecturaContexto {
        val claves = previos.map { it.clave }.toMutableSet()
        var cupoArchivos = MAX_ARCHIVOS_CONTEXTO - previos.size
        var cupoBytes = MAX_BYTES_CONTEXTO - bytesDe(previos)
        var descartados = 0
        val leidos = mutableListOf<ArchivoContexto>()
        val carpetas = mutableMapOf<String, CarpetaContexto>()
        val incompletas = mutableListOf<String>()

        for (f in elegidos) {
            val ruta = f.toPath().toAbsolutePath().normalize()
            if (Files.isDirectory(ruta)) {
                val todos = runCatching { recorrerCarpeta(ruta) }.getOrDefault(emptyList())
                carpetas[ruta.toString()] = CarpetaContexto(ruta, todos)
                val candidatos = todos.filter { it.ruta.toString() !in claves }
                val (entran, afuera) = elegirDeCarpeta(candidatos, cupoArchivos.coerceAtLeast(0), cupoBytes.coerceAtLeast(0))
                descartados += afuera
                if (afuera > 0) incompletas += ruta.toString()
                val raiz = ruta.fileName?.toString() ?: ruta.toString()
                for (c in entran) {
                    val texto = leerParaContexto(c.ruta) ?: continue
                    leidos += ArchivoContexto(
                        nombre = "$raiz/${c.relativa}",
                        contenido = texto,
                        grupo = ruta.toString(),
                        clave = c.ruta.toString(),
                        carpeta = true,
                    )
                    claves += c.ruta.toString()
                    cupoArchivos--
                    cupoBytes -= costoDe(c).toInt()
                }
            } else {
                if (ruta.toString() in claves) continue
                if (cupoArchivos <= 0) {
                    descartados++
                    continue
                }
                val texto = leerParaContexto(ruta) ?: continue
                leidos += ArchivoContexto(f.name, texto, grupo = ruta.toString(), clave = ruta.toString())
                claves += ruta.toString()
                cupoArchivos--
                cupoBytes -= minOf(texto.toByteArray(StandardCharsets.UTF_8).size, MAX_BYTES_ARCHIVO)
            }
        }
        return LecturaContexto(leidos, descartados, carpetas, incompletas)
    }

    /** Lee hasta un byte más que el tope por archivo: [prepararContexto] recorta y avisa. */
    private fun leerParaContexto(ruta: Path): String? = runCatching {
        Files.newInputStream(ruta).use { String(it.readNBytes(MAX_BYTES_ARCHIVO + 1), StandardCharsets.UTF_8) }
    }.getOrNull()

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
            abrirPestania(DocumentoUml(DocumentoUml.nuevoId(), texto, "restaurado-${version.archivo.fileName}"))
            aviso = "Restaurada la versión de ${version.fecha}."
        }
    }

    fun acercar() = fijarZoom(zoom * 1.2f)

    fun alejar() = fijarZoom(zoom / 1.2f)

    /** Zoom absoluto pedido desde la vista previa (rueda del mouse). Cada pestaña guarda el suyo. */
    fun fijarZoom(nuevo: Float) {
        val doc = activo ?: return
        doc.ajustar = false
        doc.zoom = nuevo.coerceIn(0.2f, 4f)
    }

    fun ajustarVista() {
        activo?.ajustar = true
    }

    fun limpiarAviso() {
        aviso = ""
    }

    // -----------------------------------------------------------------------

    /** Reemplaza el texto de [doc] (IA), archivando el anterior en el historial. */
    private fun aplicar(doc: DocumentoUml, texto: String) {
        val previo = doc.codigo
        if (previo.isNotBlank() && previo.trim() != texto.trim()) {
            vm.scope.launch(Dispatchers.IO) { runCatching { archivarVersion(previo) } }
        }
        doc.editar(texto.trim(), System.currentTimeMillis(), forzar = true)
        doc.editado = true
        doc.zoom = 1f
        doc.ajustar = true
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

    /**
     * Autoguardado de la sesión con debounce: escribir en cada tecla saturaría
     * el disco. La foto se toma en el hilo de la UI y se escribe en IO.
     */
    private fun programarAutoguardado() {
        autoguardadoJob?.cancel()
        autoguardadoJob = vm.scope.launch {
            delay(700)
            val docs = documentos
            val sesion = SesionUml(docs.map { it.guardada() }, activaId)
            val textos = docs.associate { it.id to it.codigo }
            withContext(Dispatchers.IO) { runCatching { guardarSesion(sesionDir(), sesion, textos) } }
        }
    }

    private fun avisoAlAbrir(abiertos: List<String>, fallos: List<String>, sinDiagrama: Int, afuera: Int): String {
        val partes = mutableListOf<String>()
        when {
            abiertos.size in 1..4 -> partes += "Abierto: ${abiertos.joinToString(", ")}."
            abiertos.size > 4 -> partes += "Abrí ${abiertos.size} diagramas."
        }
        if (sinDiagrama > 0) partes += "Salteé $sinDiagrama archivo(s) sin diagrama."
        if (afuera > 0) partes += "Quedaron sin abrir $afuera (se abren hasta $MAX_PESTANIAS_POR_VEZ pestañas por vez)."
        if (fallos.isNotEmpty()) partes += "No pude abrir: ${fallos.joinToString(", ")}."
        return partes.joinToString(" ").ifEmpty { "No encontré diagramas en lo elegido." }
    }

    private fun bloqueContexto(): String =
        if (adjuntos.isEmpty()) "" else armarContexto(adjuntos) + "\n\n"

    private fun pedirAI(sistema: String, cuerpo: String, exito: String) {
        if (generando) return
        val gateway = vm.engine?.gateway
        if (gateway == null || !vm.ready) {
            aviso = "El motor todavía no está listo. Probá de nuevo cuando termine de cargar."
            return
        }
        generando = true
        aviso = "Consultando al modelo…"
        val doc = activo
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
            if (doc == null) {
                // Sin pestañas abiertas: lo generado va a una nueva.
                abrirPestania(DocumentoUml(DocumentoUml.nuevoId(), mermaid, "diagrama-ia.mmd", editado = true))
            } else if (documentos.none { it.id == doc.id }) {
                aviso = "La pestaña se cerró antes de que respondiera la IA."
                return@launch
            } else {
                aplicar(doc, mermaid)
            }
            aviso = if (chequeo.avisos.isEmpty()) exito else "$exito (${chequeo.avisos.size} aviso(s))"
        }
    }

    /**
     * Chooser que muestra carpetas y archivos ocultos (.local, .config…): por
     * defecto Swing los esconde y no se podía llegar a diagramas guardados ahí.
     */
    private fun nuevoChooser(): JFileChooser = JFileChooser().apply { isFileHidingEnabled = false }

    private fun elegirParaAbrir(): List<File>? = elegirArchivosOCarpetas(
        "Abrir diagramas o carpetas",
        "Diagramas (Mermaid, PlantUML, Markdown)",
        EXTENSIONES_ABRIR,
    )

    private fun elegirContexto(): List<File>? = elegirArchivosOCarpetas(
        "Contexto: archivos o carpetas (código y diagramas existentes)",
        "Código y diagramas",
        EXTENSIONES_CONTEXTO.toSet(),
    )

    /**
     * Selección múltiple de archivos y carpetas. En el chooser de Swing, una
     * carpeta escrita o con doble clic se abre en vez de elegirse; por eso el
     * botón "Usar esta carpeta" elige la carpeta en la que se está parado.
     */
    private fun elegirArchivosOCarpetas(titulo: String, filtro: String, extensiones: Set<String>): List<File>? {
        val chooser = nuevoChooser()
        chooser.dialogTitle = titulo
        chooser.fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES
        chooser.isMultiSelectionEnabled = true
        chooser.fileFilter = FileNameExtensionFilter(filtro, *extensiones.toTypedArray())
        val usarCarpeta = JButton("Usar esta carpeta").apply {
            toolTipText = "Elige la carpeta que se está mostrando, con todo su contenido"
            addActionListener {
                chooser.selectedFiles = arrayOf(chooser.currentDirectory)
                chooser.approveSelection()
            }
        }
        chooser.accessory = JPanel(BorderLayout()).apply {
            border = BorderFactory.createEmptyBorder(0, 8, 0, 0)
            add(usarCarpeta, BorderLayout.SOUTH)
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return null
        return chooser.selectedFiles?.toList()?.takeIf { it.isNotEmpty() }
            ?: chooser.selectedFile?.let(::listOf)
    }

    private fun elegirParaGuardar(titulo: String, nombre: String, extension: String, carpeta: Path?): File? {
        val chooser = nuevoChooser()
        chooser.dialogTitle = titulo
        chooser.selectedFile = carpeta?.resolve(nombre)?.toFile() ?: File(nombre)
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
        private val RESULTADO_VACIO = ResultadoMermaid(diagrama = null, tipo = null)

        internal fun plantilla(kind: UmlKind, nombre: String) =
            DocumentoUml(DocumentoUml.nuevoId(), PLANTILLAS.getValue(kind), nombre)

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
