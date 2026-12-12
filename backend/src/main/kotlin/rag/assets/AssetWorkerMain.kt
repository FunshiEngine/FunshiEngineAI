package rag.assets

import assets.bridge.AssetsClient
import assets.bridge.JsonlAssetsBridge
import binarios.DescriptorStableDiffusion
import binarios.DetectorHardware
import binarios.GestorBinario
import binarios.Plataforma
import binarios.SistemaReal
import llm.api.LlmGateway
import llm.provider.CredentialStore
import llm.service.LlmService
import rag.config.AppConfig
import rag.config.AppPaths
import rag.config.FunshiEcosystemRegistry
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Worker headless JSONL de FunshiEngineAI (`FunshiEngineAI --asset-worker`).
 *
 * Permite que `FunshiEngineCLI` o `FunshiEngineAssets` (compilado con
 * `FUNSHI_ASSETS_ENABLE_AI=ON`) descubran `registry/ai.json` y deleguen
 * generación de pixel art con IA sin levantar Compose/Swing.
 *
 * Arma las dependencias reales (config, puente con FunshiAssets, hardware,
 * binario `sd`, LLM bajo demanda) y le pasa stdin/stdout a [AssetWorker], que
 * es el que habla el protocolo (y el que se prueba con dependencias falsas).
 */
object AssetWorkerMain {

    fun run(args: Array<String> = emptyArray()): Int {
        // El canal del protocolo es el stdout del proceso, tomado directo del
        // descriptor (sin la codificación de System.out). System.out pasa a
        // stderr: un println de cualquier parte del código ya no puede meterse
        // antes de la respuesta, que es la única línea que lee FunshiEngineAssets.
        val protocolo = BufferedOutputStream(FileOutputStream(FileDescriptor.out))
        System.setOut(System.err)

        val cfg = AppConfig.loadOrCreate()
        val creds = CredentialStore.inHome(AppPaths.home)
        val assetsExe = FunshiEcosystemRegistry.discoverFunshiAssets(
            funshiHome = AppPaths.funshiHome,
            configuredPath = cfg.assets.funshiAssetsPath,
        )
        val assetsBridge = assetsExe?.let {
            AssetsClient(JsonlAssetsBridge(it, funshiHome = AppPaths.funshiHome, noRegister = true))
        }

        val hardware = runCatching { DetectorHardware(SistemaReal, Plataforma.actual()).detectar() }.getOrNull()
        val sdExe = resolveSdExecutable(cfg)
        val modelsRoot = AppPaths.resolve(cfg.assets.imageModelsDir)

        var llmService: LlmService? = null
        var llmGateway: LlmGateway? = null
        val reader = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))

        try {
            AssetWorker(
                cfg = cfg,
                assetsClient = assetsBridge,
                sdExe = sdExe,
                modelsRoot = modelsRoot,
                hardware = hardware,
                ensureGateway = {
                    llmGateway ?: run {
                        val svc = llmService ?: LlmService({ cfg.llm }, AppPaths.home, creds).also {
                            llmService = it
                        }
                        svc.start(onStatus = {}).also { llmGateway = it }
                    }
                },
            ).serve(reader, protocolo)
        } finally {
            runCatching { protocolo.flush() }
            runCatching { assetsBridge?.close() }
            runCatching { llmService?.stop() }
        }
        return 0
    }

    private fun resolveSdExecutable(cfg: AppConfig): Path? {
        cfg.assets.sdBinaryPath.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val p = runCatching { Path.of(raw) }.getOrNull()
            if (p != null && Files.isRegularFile(p)) return p
        }
        val gestor = GestorBinario(DescriptorStableDiffusion, AppPaths.resolve("bin/sd"))
        return gestor.registro().activa?.let { gestor.ruta(it) }?.takeIf { Files.isRegularFile(it) }
    }
}
