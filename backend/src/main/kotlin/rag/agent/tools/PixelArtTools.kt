package rag.agent.tools

import assets.bridge.AssetsClient
import assets.bridge.JsonlAssetsBridge
import kotlinx.serialization.json.*
import llm.api.ToolSpec
import rag.agent.Artifact
import rag.agent.Tool
import rag.agent.ToolCategory
import rag.agent.ToolContext
import rag.agent.ToolResult
import rag.config.AppPaths
import rag.config.FunshiEcosystemRegistry
import java.nio.file.Files
import java.nio.file.Path

private fun sanitizeFileName(raw: String, fallback: String): String {
    val clean = raw.trim().replace('\\', '/').substringAfterLast('/')
        .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        .trim('.')
    return clean.ifBlank { fallback }
}

private fun resolveBridge(configuredPath: String): AssetsClient? {
    val exe = FunshiEcosystemRegistry.discoverFunshiAssets(
        funshiHome = AppPaths.funshiHome,
        configuredPath = configuredPath,
    ) ?: return null
    return AssetsClient(JsonlAssetsBridge(exe, funshiHome = AppPaths.funshiHome, noRegister = true))
}

/** Herramienta de chat para renderizar sprites de pixel art usando FunshiAssets. */
class PixelArtRenderTool(private val configuredAssetsPath: String = "") : Tool {
    override val category = ToolCategory.FILES
    override val spec = ToolSpec(
        name = "pixel_art_render",
        description = "Genera un sprite PNG de pixel art con paleta exacta y operaciones de dibujo (fill_rect, line, circle, ellipse, triangle, voronoi, noise_rect, outline, mirror) usando FunshiEngineAssets.",
        parametersSchema = """{"type":"object","properties":{"filename":{"type":"string","description":"Nombre del archivo PNG (ej. espada.png)"},"width":{"type":"integer"},"height":{"type":"integer"},"palette":{"type":"array","items":{"type":"string"}},"palettePreset":{"type":"string"},"ops":{"type":"array","items":{"type":"object"}}},"required":["filename","ops"]}""",
    )

    override fun describeCall(args: JsonObject): String {
        val name = args["filename"]?.jsonPrimitive?.contentOrNull ?: "sprite.png"
        return "renderizar sprite de pixel art `$name`"
    }

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val client = resolveBridge(configuredAssetsPath)
            ?: return ToolResult.Error("No se encontró el binario FunshiAssets en FUNSHI_HOME/registry/assets.json.")
        return try {
            Files.createDirectories(ctx.outputsDir)
            val fileName = sanitizeFileName(args["filename"]?.jsonPrimitive?.contentOrNull ?: "sprite.png", "sprite.png")
                .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
            val outPng = ctx.outputsDir.resolve(fileName)
            val width = (args["width"]?.jsonPrimitive?.intOrNull ?: 16).coerceIn(4, 256)
            val height = (args["height"]?.jsonPrimitive?.intOrNull ?: width).coerceIn(4, 256)
            val palette = args["palette"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                .ifEmpty {
                    val preset = args["palettePreset"]?.jsonPrimitive?.contentOrNull ?: "endesga16"
                    client.getPresetPalette(preset).colors
                }
            val ops = args["ops"] as? JsonArray ?: buildJsonArray {}
            val res = client.renderCanvas(
                outputPng = outPng,
                width = width,
                height = height,
                palette = palette,
                ops = ops,
            )
            val art = Artifact(fileName, outPng.toString(), Files.size(outPng), "image/png")
            ToolResult.Ok(
                text = "Sprite renderizado en $fileName (${res.width}x${res.height}, ${res.opsApplied} operaciones).\nGrilla:\n${res.grid.joinToString("\n")}",
                artifacts = listOf(art),
            )
        } catch (e: Exception) {
            ToolResult.Error("Error en pixel_art_render: ${e.message}")
        } finally {
            client.close()
        }
    }
}

/** Herramienta de chat para generar 16 variantes autotile + JSON Tiled desde un tile PNG. */
class PixelArtTilesetTool(private val configuredAssetsPath: String = "") : Tool {
    override val category = ToolCategory.FILES
    override val spec = ToolSpec(
        name = "pixel_art_tileset",
        description = "Genera las 16 variantes autotile (spritesheet 4x4 + archivo JSON Tiled) a partir de un tile PNG en la carpeta de salidas del chat.",
        parametersSchema = """{"type":"object","properties":{"inputFilename":{"type":"string"},"name":{"type":"string"}},"required":["inputFilename"]}""",
    )

    override fun describeCall(args: JsonObject): String {
        val name = args["inputFilename"]?.jsonPrimitive?.contentOrNull ?: "tile.png"
        return "generar autotile de 16 variantes desde `$name`"
    }

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val client = resolveBridge(configuredAssetsPath)
            ?: return ToolResult.Error("No se encontró el binario FunshiAssets.")
        return try {
            val inName = sanitizeFileName(args["inputFilename"]?.jsonPrimitive?.contentOrNull ?: "", "")
            if (inName.isBlank()) return ToolResult.Error("Falta inputFilename.")
            val inPath = ctx.outputsDir.resolve(inName)
            if (!Files.isRegularFile(inPath)) return ToolResult.Error("No existe $inName en las salidas del chat.")
            val baseName = sanitizeFileName(args["name"]?.jsonPrimitive?.contentOrNull ?: inName.removeSuffix(".png"), "autotile")
            val sheetPath = ctx.outputsDir.resolve("${baseName}_tileset.png")
            val jsonPath = ctx.outputsDir.resolve("${baseName}_tileset.json")
            val res = client.generateAutotiles16(
                tileBasePng = inPath,
                spritesheetOut = sheetPath,
                tilesetJsonOut = jsonPath,
                name = baseName,
            )
            val artifacts = listOf(
                Artifact(sheetPath.fileName.toString(), sheetPath.toString(), Files.size(sheetPath), "image/png"),
                Artifact(jsonPath.fileName.toString(), jsonPath.toString(), Files.size(jsonPath), "application/json"),
            )
            ToolResult.Ok(
                text = "Autotile generado: ${res.variantCount} variantes (${res.tileWidth}x${res.tileHeight}) en ${sheetPath.fileName} y ${jsonPath.fileName}.",
                artifacts = artifacts,
            )
        } catch (e: Exception) {
            ToolResult.Error("Error en pixel_art_tileset: ${e.message}")
        } finally {
            client.close()
        }
    }
}
