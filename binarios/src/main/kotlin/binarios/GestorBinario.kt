package binarios

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Fase de una operación del gestor (para la barra de progreso). */
enum class FaseBinario { COMPROBANDO, DESCARGANDO, EXTRAYENDO, LISTO }

data class ProgresoBinario(val fase: FaseBinario, val porcentaje: Int?, val mensaje: String)

/** Qué hacer después de que el binario falló al arrancar. */
sealed interface AccionFallo {
    /** Lanzar este otro ejecutable (la versión anterior, otra variante o una versión más vieja). */
    data class Reintentar(val ejecutable: Path, val motivo: String) : AccionFallo

    /** No hay nada que cambiar en las versiones: el error es otro (o no queda alternativa). */
    data class Rendirse(val causa: CausaFallo, val mensaje: String) : AccionFallo
}

/** Resultado de buscar una actualización. */
sealed interface Actualizacion {
    data object Desactivada : Actualizacion
    data object SinInstalacion : Actualizacion
    data class AlDia(val tag: String) : Actualizacion
    /** Descargada y verificada: se aplica en el próximo arranque. */
    data class Pendiente(val tag: String, val variante: String) : Actualizacion
    data class SinConexion(val mensaje: String) : Actualizacion
    data class Error(val mensaje: String) : Actualizacion
}

/** Un ejecutable listo para lanzar con su entorno (librerías primero). */
data class BinarioListo(val ejecutable: Path, val entorno: Map<String, String> = emptyMap())

/**
 * Para binarios que se lanzan por pedido (whisper-cli): quien lo ejecuta
 * informa cómo fue; ante un fallo recibe la acción (reintentar con otro
 * ejecutable o rendirse), igual que el arranque del servidor.
 */
interface SeguimientoBinario {
    suspend fun funciono(ejecutable: Path)

    suspend fun fallo(ejecutable: Path, codigo: Int?, log: String): AccionFallo

    /** Entorno para lanzar [ejecutable] (sus librerías primero). */
    fun entorno(ejecutable: Path): Map<String, String>
}

/** No hay binario y no se pudo conseguir uno. */
class BinarioNoDisponibleException(mensaje: String, causa: Throwable? = null, val sinConexion: Boolean = false) :
    IOException(mensaje, causa)

/**
 * Gestiona un binario nativo publicado en releases de GitHub: elige la
 * variante según el hardware, lo instala, lo actualiza **en el siguiente
 * arranque** guardando la versión anterior, y revierte versiones rotas.
 *
 * Política (decidida con el usuario, ver `doc/ARQUITECTURA.md`):
 * - Una actualización se descarga en segundo plano como `pendiente` y se
 *   activa en el próximo arranque; la activa validada pasa a `anterior`.
 * - Si la activa falla por culpa propia ([CausaFallo.BINARIO]), se marca
 *   rota (nunca se reinstala ni queda como `anterior`) y se vuelve a la
 *   anterior; si no había anterior, se instala la versión publicada más nueva
 *   de las previas a la rota. La siguiente versión que salga la reemplaza.
 * - Un fallo sin causa clara se decide probando la anterior con la misma
 *   configuración: si la anterior arranca, la culpa era de la nueva.
 * - Un fallo de la variante de GPU descarta la variante en este equipo y se
 *   usa la siguiente candidata (al final, CPU). Eso no marca la versión.
 */
class GestorBinario(
    val descriptor: DescriptorRelease,
    /** `<app-home>/bin/<id>`. */
    val base: Path,
    private val varianteFijada: () -> String = { AUTO },
    private val autoActualizar: () -> Boolean = { true },
    val plataforma: Plataforma = Plataforma.actual(),
    private val detector: () -> PerfilHardware = { DetectorHardware(SistemaReal, plataforma).detectar() },
    red: Red = RedJdk(),
    private val fuente: FuenteReleases = FuenteReleases(red),
    private val redDescargas: Red = red,
    private val extractor: Extractor = ExtractorTar,
    private val ahora: () -> String = { Instant.now().toString() },
) {
    private val mutex: Mutex = mutexes.getOrPut(base.toAbsolutePath().normalize()) { Mutex() }

    /**
     * Exclusión dentro del proceso (el [Mutex]) y entre procesos (un lock de archivo en
     * `<base>/.lock`): la app de escritorio y `--asset-worker` gestionan los mismos
     * binarios y podían pisarse el registro o perder un cambio de estado.
     */
    private suspend fun <T> bloqueado(block: suspend () -> T): T = mutex.withLock {
        Registro.bloquear(base).use { block() }
    }

    /** La activa que falló sin causa clara mientras se prueba la anterior. */
    @Volatile private var enPrueba: Instalada? = null

    /** Versiones más viejas probadas tras una rota sin anterior (tope [MAX_HACIA_ATRAS]). */
    @Volatile private var intentosHaciaAtras = 0

    /** Último estado legible (para la UI). */
    @Volatile var ultimoMensaje: String = ""
        private set

    /** Hardware del equipo: se detecta una vez por sesión. */
    val perfil: PerfilHardware by lazy { detector() }

    fun registro(): Registro = Registro.leer(base)

    fun ruta(inst: Instalada): Path = base.resolve(inst.ejecutable)

    /** Raíz de la instalación del ejecutable (para el entorno de lanzamiento). */
    fun raizDe(ejecutable: Path): Path {
        val rel = runCatching { base.toAbsolutePath().normalize().relativize(ejecutable.toAbsolutePath().normalize()) }
            .getOrNull()
        return if (rel != null && rel.nameCount > 1 && !rel.startsWith("..")) {
            base.resolve(rel.getName(0).toString())
        } else {
            ejecutable.toAbsolutePath().parent
        }
    }

    /** Entorno para lanzar [ejecutable] (sus librerías primero). */
    fun entorno(ejecutable: Path): Map<String, String> = entornoDeLanzamiento(raizDe(ejecutable), plataforma)

    /** Variantes utilizables, de la preferida a la de respaldo. */
    fun candidatas(reg: Registro = registro()): List<String> {
        val auto = descriptor.candidatas(perfil, plataforma)
        val fijada = varianteFijada().trim().ifEmpty { AUTO }
        val orden = if (fijada == AUTO) auto else listOf(fijada) + (auto - fijada)
        return orden.filterNot { reg.descartada(it) }
    }

    fun varianteDeseada(reg: Registro = registro()): String? = candidatas(reg).firstOrNull()

    /** El ejecutable activo ya instalado, sin red ni cambios (null si no hay). */
    fun ejecutableInstalado(): Path? = registro().activa?.let(::ruta)?.takeIf { it.isRegularFile() }

    /** El activo instalado con su entorno, sin red ni cambios. */
    fun listo(): BinarioListo? = ejecutableInstalado()?.let { BinarioListo(it, entorno(it)) }

    /** Seguimiento para binarios por pedido: valida o revierte según cómo fue. */
    val seguimiento: SeguimientoBinario = object : SeguimientoBinario {
        override suspend fun funciono(ejecutable: Path) = reportarExito(ejecutable)

        override suspend fun fallo(ejecutable: Path, codigo: Int?, log: String) = reportarFallo(ejecutable, codigo, log)

        override fun entorno(ejecutable: Path) = this@GestorBinario.entorno(ejecutable)
    }

    /**
     * Arranque: promueve la pendiente (si la hay) y devuelve el ejecutable a
     * lanzar; si no hay ninguno instalado, instala el último publicado.
     */
    suspend fun prepararArranque(progreso: (ProgresoBinario) -> Unit = {}): Path = bloqueado {
        enPrueba = null
        intentosHaciaAtras = 0
        var reg = registro()
        val pendiente = reg.pendiente
        if (pendiente != null) {
            reg = if (ruta(pendiente).isRegularFile()) {
                val act = reg.activa
                // Sólo una activa que funcionó puede quedar como anterior.
                val nuevaAnterior = if (act != null && act.validada) act else reg.anterior
                informar(progreso, FaseBinario.LISTO, 100, "Aplicando ${descriptor.ejecutable} ${pendiente.tag} (${pendiente.variante})")
                reg.copy(activa = pendiente.copy(validada = false), anterior = nuevaAnterior, pendiente = null)
            } else {
                reg.copy(pendiente = null)
            }
            Registro.escribir(base, reg)
            limpiar(reg)
        }
        val activa = reg.activa
        if (activa != null && ruta(activa).isRegularFile() && !reg.descartada(activa.variante)) {
            ultimoMensaje = "${descriptor.ejecutable} ${activa.tag} (${activa.variante})"
            return@bloqueado ruta(activa)
        }
        val nueva = instalarMasNueva(reg, progreso, anteriorA = null)
        val r2 = registro().copy(activa = nueva)
        Registro.escribir(base, r2)
        limpiar(r2)
        ruta(nueva)
    }

    /** El ejecutable arrancó bien. */
    suspend fun reportarExito(ejecutable: Path) = bloqueado {
        var reg = registro()
        val probada = enPrueba
        val anterior = reg.anterior
        if (probada != null && anterior != null && mismo(ejecutable, ruta(anterior))) {
            // La anterior arranca con la misma config: la culpa era de la nueva.
            reg = reg.copy(
                activa = anterior.copy(validada = true),
                anterior = null,
                rotas = reg.rotas + Rota(probada.tag, probada.variante, "falló al arrancar y la anterior sí arranca", ahora()),
            )
            ultimoMensaje = "${probada.tag} falló; se volvió a ${anterior.tag}"
        } else {
            val activa = reg.activa
            if (activa != null && mismo(ejecutable, ruta(activa)) && !activa.validada) {
                reg = reg.copy(activa = activa.copy(validada = true))
            }
        }
        enPrueba = null
        intentosHaciaAtras = 0
        Registro.escribir(base, reg)
        limpiar(reg)
    }

    /**
     * El ejecutable falló al arrancar: decide si se reintenta con otra
     * versión o variante, o si el error no es de la versión.
     */
    suspend fun reportarFallo(
        ejecutable: Path,
        codigo: Int?,
        log: String,
        progreso: (ProgresoBinario) -> Unit = {},
    ): AccionFallo = bloqueado {
        val causa = clasificarFallo(codigo, log)
        val reg = registro()
        val activa = reg.activa
        val probada = enPrueba
        if (probada != null) {
            // La anterior también falló: no es culpa de la versión nueva.
            enPrueba = null
            return@bloqueado AccionFallo.Rendirse(
                causa,
                "Falla también la versión anterior, así que el problema no es de ${probada.tag}: ${causa.descripcion}.",
            )
        }
        if (activa == null || !mismo(ejecutable, ruta(activa))) {
            // Binario propio del usuario o del PATH: no se gestionan sus versiones.
            return@bloqueado AccionFallo.Rendirse(causa, causa.descripcion)
        }
        when (causa) {
            CausaFallo.VARIANTE_GPU -> cambiarVariante(reg, activa, primeraLinea(log), progreso)
            CausaFallo.BINARIO -> marcarRota(reg, activa, motivo(codigo, log), progreso)
            CausaFallo.DESCONOCIDO -> {
                val anterior = reg.anterior
                if (anterior != null && ruta(anterior).isRegularFile()) {
                    enPrueba = activa
                    AccionFallo.Reintentar(
                        ruta(anterior),
                        "${activa.tag} falló sin causa clara; probando ${anterior.tag} para saber si es la versión.",
                    )
                } else {
                    AccionFallo.Rendirse(causa, causa.descripcion)
                }
            }
            else -> AccionFallo.Rendirse(causa, causa.descripcion)
        }
    }

    /**
     * Busca una versión más nueva (o la variante deseada si cambió) y la deja
     * como pendiente. No toca la activa: se aplica en el próximo arranque.
     */
    suspend fun buscarActualizacion(progreso: (ProgresoBinario) -> Unit = {}): Actualizacion = bloqueado {
        if (!autoActualizar()) return@bloqueado Actualizacion.Desactivada
        val reg = registro()
        val activa = reg.activa ?: return@bloqueado Actualizacion.SinInstalacion
        try {
            informar(progreso, FaseBinario.COMPROBANDO, null, "Buscando actualizaciones de ${descriptor.ejecutable}…")
            val releases = ordenadas(fuente.releases(descriptor.repo, descriptor.aceptaPrerelease))
            for (variante in candidatas(reg)) {
                val rel = releases.firstOrNull { !reg.estaRota(it.tag, variante) && assetsDe(it, variante) != null }
                    ?: continue
                val mismaVariante = variante == activa.variante
                val masNueva = descriptor.compararTags(rel.tag, activa.tag) > 0
                if (mismaVariante && !masNueva) {
                    ultimoMensaje = "${descriptor.ejecutable} ${activa.tag} (al día)"
                    return@bloqueado Actualizacion.AlDia(activa.tag)
                }
                val pend = reg.pendiente
                if (pend != null && pend.tag == rel.tag && pend.variante == variante && ruta(pend).isRegularFile()) {
                    return@bloqueado Actualizacion.Pendiente(pend.tag, pend.variante)
                }
                val nueva = instalar(rel, variante, assetsDe(rel, variante)!!, progreso)
                val r2 = registro().copy(pendiente = nueva)
                Registro.escribir(base, r2)
                limpiar(r2)
                ultimoMensaje = "${descriptor.ejecutable} ${nueva.tag} (${nueva.variante}) lista: se aplicará en el próximo arranque"
                return@bloqueado Actualizacion.Pendiente(nueva.tag, nueva.variante)
            }
            Actualizacion.AlDia(activa.tag)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SinConexionException) {
            ultimoMensaje = "${descriptor.ejecutable} ${activa.tag} (sin conexión para buscar actualizaciones)"
            Actualizacion.SinConexion(e.message ?: "Sin conexión")
        } catch (e: Exception) {
            Actualizacion.Error(e.message ?: e.toString())
        }
    }

    /** Olvida que una variante falló (el usuario la eligió a mano para reintentar). */
    suspend fun olvidarDescarte(variante: String) = bloqueado {
        val reg = registro()
        Registro.escribir(base, reg.copy(variantesDescartadas = reg.variantesDescartadas.filterNot { it.variante == variante }))
    }

    // ------------------------------------------------------------------------

    private suspend fun marcarRota(
        reg: Registro,
        rota: Instalada,
        motivo: String,
        progreso: (ProgresoBinario) -> Unit,
    ): AccionFallo {
        val conRota = reg.copy(rotas = reg.rotas + Rota(rota.tag, rota.variante, motivo, ahora()))
        val anterior = reg.anterior
        if (anterior != null && ruta(anterior).isRegularFile()) {
            val r2 = conRota.copy(activa = anterior, anterior = null)
            Registro.escribir(base, r2)
            limpiar(r2)
            ultimoMensaje = "${rota.tag} está rota ($motivo); se volvió a ${anterior.tag}. " +
                "Se reemplazará cuando salga la siguiente versión."
            return AccionFallo.Reintentar(ruta(anterior), ultimoMensaje)
        }
        // Era la única: se baja la más nueva de las versiones previas a la rota.
        Registro.escribir(base, conRota)
        if (++intentosHaciaAtras > MAX_HACIA_ATRAS) {
            return AccionFallo.Rendirse(
                CausaFallo.BINARIO,
                "Ninguna de las últimas versiones de ${descriptor.ejecutable} arranca en este equipo: $motivo",
            )
        }
        val vieja = try {
            instalarMasNueva(conRota, progreso, anteriorA = rota.tag)
        } catch (e: BinarioNoDisponibleException) {
            return AccionFallo.Rendirse(CausaFallo.BINARIO, "${rota.tag} está rota ($motivo) y no se pudo bajar otra: ${e.message}")
        }
        val r2 = registro().copy(activa = vieja, anterior = null)
        Registro.escribir(base, r2)
        limpiar(r2)
        ultimoMensaje = "${rota.tag} está rota ($motivo); se instaló ${vieja.tag} mientras sale la siguiente."
        return AccionFallo.Reintentar(ruta(vieja), ultimoMensaje)
    }

    private suspend fun cambiarVariante(
        reg: Registro,
        activa: Instalada,
        motivo: String,
        progreso: (ProgresoBinario) -> Unit,
    ): AccionFallo {
        val r1 = reg.copy(
            variantesDescartadas = reg.variantesDescartadas + Descartada(activa.variante, motivo, ahora()),
            // Una anterior de la misma variante tampoco sirve.
            anterior = reg.anterior?.takeIf { it.variante != activa.variante },
        )
        Registro.escribir(base, r1)
        val siguiente = candidatas(r1).firstOrNull()
            ?: return AccionFallo.Rendirse(CausaFallo.VARIANTE_GPU, "No queda ninguna variante utilizable: $motivo")
        val nueva = try {
            // Misma versión en la otra variante, si está publicada; si no, la más nueva.
            val rel = ordenadas(fuente.releases(descriptor.repo, descriptor.aceptaPrerelease)).firstOrNull { it.tag == activa.tag }
            val assets = rel?.let { assetsDe(it, siguiente) }
            if (rel != null && assets != null && !r1.estaRota(rel.tag, siguiente)) {
                instalar(rel, siguiente, assets, progreso)
            } else {
                instalarMasNueva(r1, progreso, anteriorA = null)
            }
        } catch (e: BinarioNoDisponibleException) {
            return AccionFallo.Rendirse(CausaFallo.VARIANTE_GPU, "${activa.variante} no funciona y no se pudo bajar $siguiente: ${e.message}")
        }
        val r2 = registro().copy(activa = nueva)
        Registro.escribir(base, r2)
        limpiar(r2)
        ultimoMensaje = "La variante ${activa.variante} no funciona en este equipo ($motivo); se usa ${nueva.variante}."
        return AccionFallo.Reintentar(ruta(nueva), ultimoMensaje)
    }

    /**
     * Instala la versión publicada más nueva (o la más nueva anterior a
     * [anteriorA]) para la primera variante utilizable que la tenga. No toca
     * el registro: devuelve la instalación.
     */
    private suspend fun instalarMasNueva(
        reg: Registro,
        progreso: (ProgresoBinario) -> Unit,
        anteriorA: String?,
    ): Instalada {
        informar(progreso, FaseBinario.COMPROBANDO, null, "Buscando ${descriptor.ejecutable} para ${plataforma}…")
        val releases = try {
            ordenadas(fuente.releases(descriptor.repo, descriptor.aceptaPrerelease))
        } catch (e: SinConexionException) {
            throw BinarioNoDisponibleException(
                "No hay ${descriptor.ejecutable} instalado y no hay conexión para descargarlo.", e, sinConexion = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw BinarioNoDisponibleException("No se pudo consultar las releases de ${descriptor.repo}: ${e.message}", e)
        }.filter { anteriorA == null || descriptor.compararTags(it.tag, anteriorA) < 0 }
        val variantes = candidatas(reg)
        if (variantes.isEmpty()) {
            throw BinarioNoDisponibleException("No hay binarios oficiales de ${descriptor.ejecutable} para $plataforma.")
        }
        for (variante in variantes) {
            for (rel in releases) {
                if (reg.estaRota(rel.tag, variante)) continue
                val assets = assetsDe(rel, variante) ?: continue
                return try {
                    instalar(rel, variante, assets, progreso)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SinConexionException) {
                    throw BinarioNoDisponibleException("Se cortó la conexión al descargar ${rel.tag}: ${e.message}", e, true)
                } catch (e: Exception) {
                    throw BinarioNoDisponibleException("No se pudo instalar ${descriptor.ejecutable} ${rel.tag}: ${e.message}", e)
                }
            }
        }
        throw BinarioNoDisponibleException(
            "Ninguna release reciente de ${descriptor.repo} publica ${descriptor.ejecutable} para $plataforma " +
                "(variantes: ${variantes.joinToString()}).",
        )
    }

    /** Descarga, verifica, extrae e instala en `<base>/<tag>-<variante>/`. */
    private suspend fun instalar(
        rel: ReleaseGithub,
        variante: String,
        assets: List<AssetGithub>,
        progreso: (ProgresoBinario) -> Unit,
    ): Instalada = withContext(Dispatchers.IO) {
        val nombreDir = "${rel.tag}-$variante"
        val descargas = base.resolve("descargas")
        val total = assets.sumOf { it.size }.coerceAtLeast(1)
        var previos = 0L
        for (a in assets) {
            val msg = "Descargando ${descriptor.ejecutable} ${rel.tag} ($variante)"
            redDescargas.descargar(a.url, descargas.resolve(a.name), a.size, a.sha256) { hecho, _ ->
                val pct = ((previos + hecho) * 100 / total).toInt().coerceIn(0, 100)
                informar(progreso, FaseBinario.DESCARGANDO, pct, "$msg: ${mb(previos + hecho)} / ${mb(total)}")
            }
            previos += a.size
        }
        informar(progreso, FaseBinario.EXTRAYENDO, null, "Instalando ${descriptor.ejecutable} ${rel.tag} ($variante)…")
        val tmp = base.resolve("$nombreDir.tmp")
        borrarArbol(tmp)
        Files.createDirectories(tmp)
        for (a in assets) extractor.extraer(descargas.resolve(a.name), tmp)
        val nombreExe = descriptor.ejecutable + plataforma.sufijoEjecutable
        val exeTmp = buscarEjecutable(tmp, nombreExe)
        if (exeTmp == null) {
            borrarArbol(tmp)
            throw IOException("${rel.tag} no trae $nombreExe dentro de ${assets.first().name}.")
        }
        val relativo = tmp.relativize(exeTmp)
        val destino = base.resolve(nombreDir)
        borrarArbol(destino)
        Files.move(tmp, destino)
        val exe = destino.resolve(relativo.toString())
        hacerEjecutable(exe)
        assets.forEach { runCatching { Files.deleteIfExists(descargas.resolve(it.name)) } }
        informar(progreso, FaseBinario.LISTO, 100, "${descriptor.ejecutable} ${rel.tag} ($variante) instalado")
        Instalada(
            tag = rel.tag,
            variante = variante,
            assets = assets.map { it.name },
            dir = nombreDir,
            ejecutable = base.relativize(exe).toString().replace('\\', '/'),
            validada = false,
            fecha = ahora(),
        )
    }

    private fun assetsDe(rel: ReleaseGithub, variante: String) =
        descriptor.assets(rel, variante, plataforma, perfil)?.takeIf { it.isNotEmpty() }

    private fun ordenadas(releases: List<ReleaseGithub>) =
        releases.filter { descriptor.tagValido(it.tag) }.sortedWith { a, b -> descriptor.compararTags(b.tag, a.tag) }

    /** Deja en disco sólo activa, anterior y pendiente (y la carpeta de descargas a medias). */
    private fun limpiar(reg: Registro) {
        val conservar = setOfNotNull(reg.activa?.dir, reg.anterior?.dir, reg.pendiente?.dir, "descargas")
        if (!base.isDirectory()) return
        Files.list(base).use { s -> s.toList() }
            .filter { it.isDirectory() && it.name !in conservar }
            .forEach { borrarArbol(it) }
    }

    private fun mismo(a: Path, b: Path) = a.toAbsolutePath().normalize() == b.toAbsolutePath().normalize()

    private fun informar(progreso: (ProgresoBinario) -> Unit, fase: FaseBinario, pct: Int?, msg: String) {
        ultimoMensaje = msg
        progreso(ProgresoBinario(fase, pct, msg))
    }

    companion object {
        const val AUTO = "auto"
        const val MAX_HACIA_ATRAS = 5
        private val mutexes = ConcurrentHashMap<Path, Mutex>()

        private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

        /** Primera línea del log que parece un error (para el motivo). */
        fun primeraLinea(log: String): String =
            log.lines().map { it.trim() }.firstOrNull { l ->
                val x = l.lowercase()
                listOf("error", "failed", "fatal", "illegal", "abort", "cannot", "not found").any { it in x }
            }?.take(200) ?: log.lines().lastOrNull { it.isNotBlank() }?.trim()?.take(200).orEmpty()

        fun motivo(codigo: Int?, log: String): String = when (codigo) {
            null -> "no se pudo ejecutar"
            132 -> "instrucción ilegal (SIGILL)"
            134 -> "abortó al arrancar (SIGABRT)"
            135 -> "error de bus (SIGBUS)"
            139 -> "violación de segmento (SIGSEGV)"
            else -> primeraLinea(log).ifBlank { "código $codigo" }
        }
    }
}
