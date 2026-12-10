package assets.config

import kotlinx.serialization.Serializable

@Serializable
enum class PixelGenerationMode {
    AGENT,
    DIFFUSION,
    HYBRID,
    FROM_IMAGE,
}

@Serializable
enum class PixelSpriteType {
    BLOCK,
    ICON,
    CHARACTER,
    FREEFORM,
}

/**
 * Configuración de la pantalla Assets, puente con FunshiAssets y motor local
 * de difusión Pixel Art XL (stable-diffusion.cpp).
 */
@Serializable
data class AssetsConfig(
    /** Ruta manual opcional al binario FunshiAssets (si está vacía se usa registry/assets.json). */
    val funshiAssetsPath: String = "",
    /** Modo de generación inicial en la pantalla Assets. */
    val defaultMode: PixelGenerationMode = PixelGenerationMode.AGENT,
    /** Lado por defecto del lienzo de pixel art (16, 24, 32, 48, 64, 128). */
    val defaultSize: Int = 32,
    /** Preset de paleta por defecto ("pico8", "endesga16", "gb4", "dungeon16", "terreno16"). */
    val defaultPalettePreset: String = "endesga16",
    /** Directorio de modelos de difusión relativo a app-home. */
    val imageModelsDir: String = "models/imagen",
    /** Ruta manual opcional al binario `sd` de stable-diffusion.cpp (vacío = gestionado por :binarios). */
    val sdBinaryPath: String = "",
    /** Archivo del modelo base SDXL dentro de `<imageModelsDir>/base/`. */
    val sdBaseModel: String = "sd_xl_base_1.0.safetensors",
    /** Archivo del VAE fijo dentro de `<imageModelsDir>/vae/` (obligatorio para evitar NaN en fp16). */
    val sdVaeModel: String = "sdxl_vae.safetensors",
    /** Archivo del LoRA Pixel Art XL dentro de `<imageModelsDir>/loras/`. */
    val sdLoraModel: String = "pixel-art-xl.safetensors",
    /** Fuerza del LoRA Pixel Art XL (1.2 recomendada con LCM; 1.0 en SDXL estándar). */
    val sdLoraStrength: Double = 1.2,
    /** Si está activo, combina `sdLcmLoraModel` (8 pasos, CFG 1.5) para acelerar en GPU de consumo. */
    val useLcm: Boolean = true,
    /** Archivo del LoRA LCM-SDXL dentro de `<imageModelsDir>/loras/`. */
    val sdLcmLoraModel: String = "lcm-lora-sdxl.safetensors",
    /** Pasos de inferencia (8 con LCM, 24 en modo estándar). */
    val sdSteps: Int = 8,
    /** Guidance scale / CFG (1.5 con LCM, 7.0 en modo estándar). */
    val sdCfgScale: Double = 1.5,
    /** Factor de reducción post-difusión (8 recomendado para Pixel Art XL: 1024 -> 128). */
    val downscaleFactor: Int = 8,
    /** Método de reducción/cuantización en FunshiAssets ("cell_mode", "nearest", "box"). */
    val quantizeMethod: String = "cell_mode",
    /** Máximo de pasos del agente pintor por turno. */
    val maxAgentSteps: Int = 48,
) {
    fun validate(): List<String> = buildList {
        if (defaultSize !in 4..512) add("defaultSize debe estar entre 4 y 512.")
        if (sdLoraStrength !in 0.1..2.0) add("sdLoraStrength debe estar entre 0.1 y 2.0.")
        if (sdSteps !in 1..100) add("sdSteps debe estar entre 1 y 100.")
        if (sdCfgScale !in 0.5..20.0) add("sdCfgScale debe estar entre 0.5 y 20.0.")
        if (downscaleFactor !in 1..32) add("downscaleFactor debe estar entre 1 y 32.")
        if (maxAgentSteps !in 4..80) add("maxAgentSteps debe estar entre 4 y 80.")
    }
}
