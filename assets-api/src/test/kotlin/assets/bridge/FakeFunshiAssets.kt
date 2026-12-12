package assets.bridge

import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Un `FunshiAssets --serve-jsonl` de mentira para probar [JsonlAssetsBridge]
 * con un proceso real, sin compilar FunshiEngineAssets.
 *
 * Se lanza con la misma JVM del test (`java -cp <classpath> assets.bridge.FakeFunshiAssets`),
 * así que no hace falta ningún binario en la máquina. Con `--crlf` termina
 * cada línea con `\r\n`, como el FunshiAssets real en Windows.
 *
 * Comandos:
 * - `eco`: devuelve el comando, los argumentos y las variables que recibió.
 * - `version` y `pixel.palette` (con `listPresets`): respuestas mínimas reales.
 * - `falla`: `ok:false` con el código `bad_args`.
 * - `basura`: sólo líneas que no son JSON (200), sin respuesta.
 * - `ruido_stdout`: una línea que no es JSON y una respuesta con otro id
 *   antes de la respuesta buena (como un aviso que se cuela en stdout).
 * - `morir`: termina sin responder.
 * - `morir_una_vez`: termina sin responder si no existe `args.marca`; si
 *   existe, responde como `eco`. Así se prueba el reinicio con reintento.
 * - `colgar`: no responde nunca (como un FunshiAssets trabado).
 * - `ruido`: escribe `args.bytes` bytes en stderr (y una última línea
 *   `args.ultima`, si viene) antes de responder como `eco`. Si nadie lee
 *   stderr, el pipe se llena y el proceso queda bloqueado escribiendo.
 */
object FakeFunshiAssets {
    @JvmStatic
    fun main(args: Array<String>) {
        val fin = if ("--crlf" in args) "\r\n" else "\n"
        val salida = PrintStream(System.out, false, StandardCharsets.UTF_8)
        // Como el real: algo de log en stderr que el puente no debe leer como respuesta.
        System.err.println("FakeFunshiAssets listo")
        val entrada = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))
        while (true) {
            val linea = entrada.readLine() ?: break
            if (linea.isBlank()) continue
            val req = Json.parseToJsonElement(linea).jsonObject
            val id = req["id"]
            val comando = req["command"]?.jsonPrimitive?.content.orEmpty()
            val argumentos = req["args"] as? JsonObject ?: buildJsonObject {}
            val respuesta: String = when (comando) {
                "basura" -> List(200) { "esto no es json" }.joinToString(fin)
                "ruido_stdout" -> listOf(
                    "aviso de una libreria: cargando",
                    buildJsonObject { put("id", -1); put("ok", true); putJsonObject("result") { put("otro", true) } }.toString(),
                    ok(id, eco(comando, argumentos)),
                ).joinToString(fin)
                "morir" -> exitProcess(3)
                "colgar" -> {
                    Thread.sleep(Long.MAX_VALUE)
                    error("no se llega")
                }
                "ruido" -> {
                    val bytes = argumentos["bytes"]?.jsonPrimitive?.int ?: 0
                    val linea = "x".repeat(99) + "\n"
                    val err = PrintStream(System.err, false, StandardCharsets.UTF_8)
                    var escritos = 0
                    while (escritos < bytes) {
                        err.print(linea)
                        escritos += linea.length
                    }
                    argumentos["ultima"]?.jsonPrimitive?.content?.let { err.println(it) }
                    err.flush()
                    if (argumentos["despues"]?.jsonPrimitive?.content == "morir") exitProcess(3)
                    ok(id, eco(comando, argumentos))
                }
                "morir_una_vez" -> {
                    val marca = Path.of(argumentos["marca"]!!.jsonPrimitive.content)
                    if (!Files.exists(marca)) {
                        Files.writeString(marca, "ya morí una vez")
                        exitProcess(3)
                    }
                    ok(id, eco(comando, argumentos))
                }
                "falla" -> buildJsonObject {
                    if (id != null) put("id", id)
                    put("ok", false)
                    putJsonObject("error") {
                        put("code", "bad_args")
                        put("message", "Faltan argumentos para el ñandú")
                    }
                }.toString()
                "version" -> ok(id, buildJsonObject { put("version", "9.9.9") })
                "pixel.palette" -> ok(
                    id,
                    buildJsonObject {
                        putJsonArray("presets") { add("endesga16"); add("pico8") }
                    },
                )
                else -> ok(id, eco(comando, argumentos))
            }
            salida.print(respuesta + fin)
            salida.flush()
        }
    }

    private fun eco(comando: String, argumentos: JsonObject) = buildJsonObject {
        put("command", comando)
        put("args", argumentos)
        put("funshiHome", System.getenv("FUNSHI_HOME") ?: "")
        put("noRegister", System.getenv("FUNSHI_ASSETS_NO_REGISTER") ?: "")
        put("pid", ProcessHandle.current().pid())
    }

    private fun ok(id: JsonElement?, result: JsonObject): String = buildJsonObject {
        if (id != null) put("id", id)
        put("ok", true)
        put("result", result)
    }.toString()

    /** Línea de comando para lanzarlo desde un test. */
    fun commandLine(vararg extra: String): List<String> {
        val exe = if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) "java.exe" else "java"
        val java = Path.of(System.getProperty("java.home"), "bin", exe).toString()
        return listOf(java, "-cp", System.getProperty("java.class.path"), FakeFunshiAssets::class.java.name) + extra
    }
}
