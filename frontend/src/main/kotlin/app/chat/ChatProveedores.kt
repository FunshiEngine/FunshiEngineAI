package app.chat

import app.core.looksLikeVoiceModelName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import llm.config.ApiPreset
import llm.provider.KeySource
import llm.provider.ProviderSpec
import llm.provider.Providers

/**
 * Un proveedor tal como lo ve la pantalla: su clave **enmascarada** y de
 * dónde sale (guardada, referencia, variable de entorno). La clave completa
 * nunca llega a la UI.
 */
data class UiProveedor(
    /** Id de la clave en `credentials.json` ("google", "custom:mi-host:8000"…). */
    val keyId: String,
    val label: String,
    val baseUrl: String,
    val spec: ProviderSpec?,
    /** "****a9Fk", "{env:GEMINI_API_KEY}" o "" si no hay. */
    val masked: String,
    val source: KeySource,
    /** Variable de entorno que aporta la clave, si es esa la fuente. */
    val envVar: String?,
    val needsKey: Boolean,
    /** APIs guardadas de este proveedor. */
    val apis: Int,
)

/** Relee el estado de los proveedores (claves enmascaradas). */
internal fun ChatViewModel.refreshProveedores() {
    val cred = llmService.credentials
    val presets = config.llm.apiPresets
    val fijos = Providers.all.filter { it.id != Providers.CUSTOM }.map { spec ->
        UiProveedor(
            keyId = spec.id,
            label = spec.label,
            baseUrl = spec.baseUrl,
            spec = spec,
            masked = cred.masked(spec.id),
            source = cred.source(spec.id),
            envVar = cred.envVarInUse(spec.id),
            needsKey = spec.needsKey,
            apis = presets.count { Providers.keyIdFor(it.baseUrl) == spec.id },
        )
    }
    // Servidores propios: uno por host con APIs guardadas o con clave guardada.
    val propios = (presets.map { Providers.keyIdFor(it.baseUrl) } + cred.storedIds())
        .filter { it.startsWith(Providers.CUSTOM + ":") }
        .distinct()
        .map { id ->
            val url = presets.firstOrNull { Providers.keyIdFor(it.baseUrl) == id }?.baseUrl.orEmpty()
            UiProveedor(
                keyId = id,
                label = "Personalizado · " + id.removePrefix(Providers.CUSTOM + ":"),
                baseUrl = url,
                spec = null,
                masked = cred.masked(id),
                source = cred.source(id),
                envVar = null,
                needsKey = !Providers.isLocalUrl(url),
                apis = presets.count { Providers.keyIdFor(it.baseUrl) == id },
            )
        }
    proveedores = fijos + propios
}

/** Guarda la clave (o una referencia `{env:…}` / `{file:…}`) de un proveedor. */
internal fun ChatViewModel.setClaveProveedor(keyId: String, valor: String) {
    val v = valor.trim()
    if (v.isEmpty()) return
    try {
        llmService.credentials.set(keyId, v)
        mensajeProveedor = keyId to "Clave guardada."
    } catch (e: Exception) {
        mensajeProveedor = keyId to "No se pudo guardar la clave: ${e.message}"
    }
    refreshProveedores()
    restartGateway()
}

/** Borra la clave guardada (queda la variable de entorno estándar, si existe). */
internal fun ChatViewModel.quitarClaveProveedor(keyId: String) {
    llmService.credentials.remove(keyId)
    mensajeProveedor = keyId to "Clave borrada."
    refreshProveedores()
}

/**
 * Lista los modelos del proveedor (`GET /models`). También sirve de prueba de
 * conexión: si responde, la clave funciona.
 */
internal fun ChatViewModel.listarModelosProveedor(p: UiProveedor) {
    if (p.baseUrl.isBlank()) {
        mensajeProveedor = p.keyId to "Este proveedor no tiene URL: agrega una API con su URL."
        return
    }
    if (p.needsKey && p.source == KeySource.NINGUNA) {
        mensajeProveedor = p.keyId to "Falta la clave: cárgala primero."
        return
    }
    proveedorOcupado = p.keyId
    mensajeProveedor = p.keyId to "Consultando modelos…"
    scope.launch {
        try {
            val nombres = withContext(Dispatchers.IO) {
                val gw = llmService.remoteGateway(p.baseUrl, p.spec?.defaultModel.orEmpty(), timeoutMs = 20_000)
                try { withTimeout(20_000) { gw.listModels() } } finally { gw.close() }
            }.map { it.removePrefix("models/") }.sorted()
            modelosProveedor = modelosProveedor + (p.keyId to nombres)
            mensajeProveedor = p.keyId to
                if (nombres.isEmpty()) "Conexión OK, pero no devolvió modelos." else "Conexión OK: ${nombres.size} modelo(s)."
        } catch (e: TimeoutCancellationException) {
            mensajeProveedor = p.keyId to "Sin respuesta en 20 s: revisa la URL y la conexión."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mensajeProveedor = p.keyId to friendly(e)
        } finally {
            proveedorOcupado = null
        }
    }
}

/**
 * Usa [modelo] del proveedor: reutiliza la API guardada con esa URL y ese
 * modelo, o crea una nueva, y la activa (modo remoto).
 */
internal fun ChatViewModel.usarModeloProveedor(p: UiProveedor, modelo: String) {
    if (looksLikeVoiceModelName(modelo)) {
        mensajeProveedor = p.keyId to "\"$modelo\" es un modelo de voz: se elige en Ajustes → Voz."
        return
    }
    val existente = config.llm.apiPresets.firstOrNull { it.baseUrl == p.baseUrl && it.model == modelo }
    val preset = existente ?: ApiPreset(
        id = "api-${p.keyId.hashCode().toUInt().toString(36)}-${modelo.hashCode().toUInt().toString(36)}",
        label = "${p.spec?.label ?: p.label} · $modelo",
        baseUrl = p.baseUrl,
        model = modelo,
    ).also { models.addApi(it) }
    activateApi(preset)
    refreshProveedores()
}
