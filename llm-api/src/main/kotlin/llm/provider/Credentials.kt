package llm.provider

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** De dónde sale la clave efectiva de un proveedor. */
enum class KeySource(val descripcion: String) {
    GUARDADA("guardada"),
    REFERENCIA_ENV("referencia a variable"),
    REFERENCIA_ARCHIVO("referencia a archivo"),
    VARIABLE_ENTORNO("variable de entorno"),
    NINGUNA("sin clave"),
}

@Serializable
private data class CredentialsFile(val version: Int = 1, val keys: Map<String, String> = emptyMap())

/**
 * Las claves de API, **una por proveedor**, en `<app-home>/config/credentials.json`
 * (permisos 600 en POSIX), nunca en `app-config.json`: así compartir o exportar
 * la config no lleva secretos.
 *
 * Cada valor puede ser la clave tal cual o una referencia `{env:VAR}` /
 * `{file:ruta}` ([ConfigRefs]). Si no hay nada guardado, se usa la variable de
 * entorno estándar del proveedor (`OPENAI_API_KEY`, `GEMINI_API_KEY`…).
 *
 * Las claves no se escriben nunca en logs ni en mensajes: la UI usa [masked].
 */
class CredentialStore(
    val file: Path,
    private val env: (String) -> String? = System::getenv,
) {
    private val lock = Any()
    private var cache: Map<String, String> = emptyMap()
    private var cacheStamp: Long = Long.MIN_VALUE

    /** Valor guardado tal cual (clave o referencia), o null. */
    fun stored(keyId: String): String? = load()[keyId]?.takeIf { it.isNotBlank() }

    /** Ids con algo guardado. */
    fun storedIds(): Set<String> = load().filterValues { it.isNotBlank() }.keys

    /** Clave efectiva: guardada (resuelta) → variable de entorno estándar → "". */
    fun effective(keyId: String): String {
        stored(keyId)?.let { return ConfigRefs.resolve(it, file.parent ?: Path.of("."), env) }
        return envFallback(keyId)?.second.orEmpty()
    }

    /** Clave efectiva para una URL base (deduce el proveedor). */
    fun keyFor(baseUrl: String): String = effective(Providers.keyIdFor(baseUrl))

    fun has(keyId: String): Boolean = effective(keyId).isNotBlank()

    fun source(keyId: String): KeySource {
        val s = stored(keyId)
        return when {
            s == null -> if (envFallback(keyId) != null) KeySource.VARIABLE_ENTORNO else KeySource.NINGUNA
            s.contains("{env:") -> KeySource.REFERENCIA_ENV
            s.contains("{file:") -> KeySource.REFERENCIA_ARCHIVO
            else -> KeySource.GUARDADA
        }
    }

    /**
     * Para mostrar: una referencia se muestra tal cual (no es secreta); una
     * clave, como `****` + sus 4 últimos caracteres; "" si no hay.
     */
    fun masked(keyId: String): String {
        val s = stored(keyId)
        if (s != null && ConfigRefs.isReference(s)) return s
        return mask(effective(keyId))
    }

    /** Nombre de la variable de entorno que aporta la clave, si es esa la fuente. */
    fun envVarInUse(keyId: String): String? = if (stored(keyId) == null) envFallback(keyId)?.first else null

    /** Guarda (o borra, si [value] queda vacío) la clave de [keyId]. */
    fun set(keyId: String, value: String) = synchronized(lock) {
        val v = value.trim()
        val nuevo = load().toMutableMap()
        if (v.isEmpty()) nuevo.remove(keyId) else nuevo[keyId] = v
        write(nuevo)
    }

    fun remove(keyId: String) = set(keyId, "")

    /** Agrega las que todavía no estén guardadas (migración): nunca pisa una existente. */
    fun mergeIfAbsent(keys: Map<String, String>) = synchronized(lock) {
        val actual = load()
        val faltan = keys.filter { (id, v) -> v.isNotBlank() && actual[id].isNullOrBlank() }
        if (faltan.isNotEmpty()) write(actual + faltan)
    }

    private fun envFallback(keyId: String): Pair<String, String>? {
        val spec = Providers.byId(keyId) ?: return null
        return spec.envVars.firstNotNullOfOrNull { name -> env(name)?.takeIf { it.isNotBlank() }?.let { name to it.trim() } }
    }

    private fun load(): Map<String, String> = synchronized(lock) {
        val stamp = runCatching { Files.getLastModifiedTime(file).toMillis() + Files.size(file) }.getOrDefault(-1L)
        if (stamp != cacheStamp) {
            cache = if (stamp < 0) emptyMap() else runCatching {
                JSON.decodeFromString(CredentialsFile.serializer(), Files.readString(file)).keys
            }.getOrDefault(emptyMap())
            cacheStamp = stamp
        }
        cache
    }

    private fun write(keys: Map<String, String>) {
        val dir = file.parent ?: Path.of(".")
        Files.createDirectories(dir)
        val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()
        val tmp = if (posix) {
            Files.createTempFile(dir, "credentials", ".tmp", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        } else {
            Files.createTempFile(dir, "credentials", ".tmp")
        }
        try {
            Files.writeString(tmp, JSON.encodeToString(CredentialsFile.serializer(), CredentialsFile(keys = keys.toSortedMap())))
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
            }
            if (posix) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        } finally {
            Files.deleteIfExists(tmp)
        }
        cacheStamp = Long.MIN_VALUE
    }

    companion object {
        private val JSON = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

        fun mask(key: String): String = when {
            key.isBlank() -> ""
            key.length <= 8 -> "****"
            else -> "****" + key.takeLast(4)
        }

        /** El archivo de claves dentro del `app-home`. */
        fun inHome(home: Path): CredentialStore = CredentialStore(home.resolve("config").resolve("credentials.json"))
    }
}
