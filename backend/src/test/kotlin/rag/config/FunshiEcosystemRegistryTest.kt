package rag.config

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rag.mcp.McpConfig
import rag.mcp.McpServerConfig

class FunshiEcosystemRegistryTest {

    @Test
    fun `resuelve FUNSHI_HOME segun plataforma y variable explicita`(@TempDir tmp: Path) {
        val explicita = tmp.resolve("mi-home")
        assertEquals(
            explicita.toAbsolutePath().normalize(),
            FunshiEcosystemRegistry.resolveFunshiHome(
                funshiHomeProp = null,
                env = { k -> if (k == "FUNSHI_HOME") explicita.toString() else null },
                osName = "Linux",
                userHome = tmp.toString(),
            ),
        )

        val xdg = tmp.resolve("xdg")
        assertEquals(
            xdg.resolve("FunshiEngine").toAbsolutePath().normalize(),
            FunshiEcosystemRegistry.resolveFunshiHome(
                funshiHomeProp = null,
                env = { k -> if (k == "XDG_DATA_HOME") xdg.toString() else null },
                osName = "Linux",
                userHome = tmp.toString(),
            ),
        )

        val localAppData = tmp.resolve("LocalAppData")
        assertEquals(
            localAppData.resolve("FunshiEngine").toAbsolutePath().normalize(),
            FunshiEcosystemRegistry.resolveFunshiHome(
                funshiHomeProp = null,
                env = { k -> if (k == "LOCALAPPDATA") localAppData.toString() else null },
                osName = "Windows 11",
                userHome = tmp.toString(),
            ),
        )
    }

    @Test
    fun `registra ai y autodescubre FunshiEngineMCP desde registry`(@TempDir home: Path) {
        FunshiEcosystemRegistry.registerAi(home, version = "1.1.1", executable = "/opt/FunshiEngineAI")
        val aiJson = home.resolve("registry/ai.json")
        assertTrue(Files.isRegularFile(aiJson))
        val aiRecord = AppJson.decodeFromString(FunshiToolRecord.serializer(), Files.readString(aiJson))
        assertEquals("ai", aiRecord.tool)
        assertEquals("1.1.1", aiRecord.version)

        // Sin mcp.json no descubre nada.
        assertNull(FunshiEcosystemRegistry.discoverFunshiMcpServer(home))

        // Con mcp.json apuntando a un binario real, autodescubre y lo agrega una sola vez.
        val fakeBin = Files.writeString(home.resolve("FunshiMCP"), "#!/bin/sh\n")
        val mcpJson = home.resolve("registry/mcp.json")
        Files.writeString(
            mcpJson,
            AppJson.encodeToString(
                FunshiToolRecord(
                    schemaVersion = 1,
                    tool = "mcp",
                    executable = fakeBin.toString(),
                    command = fakeBin.toString(),
                    args = listOf("--stdio"),
                    transport = "stdio",
                ),
            ),
        )

        val discovered = FunshiEcosystemRegistry.discoverFunshiMcpServer(home)
        assertNotNull(discovered)
        assertEquals(FunshiEcosystemRegistry.FUNSHI_MCP_SERVER_ID, discovered!!.id)
        assertEquals("stdio", discovered.transport)
        assertEquals(listOf("--stdio"), discovered.args)
        assertEquals(home.toAbsolutePath().normalize().toString(), discovered.env["FUNSHI_HOME"])

        val merged = FunshiEcosystemRegistry.mergeDiscoveredMcp(AppConfig(), home)
        assertEquals(1, merged.mcp.servers.size)

        // Si el usuario ya configuro funshi-engine, no lo duplica ni sobreescribe.
        val custom = AppConfig(
            mcp = McpConfig(
                servers = listOf(
                    McpServerConfig(
                        id = FunshiEcosystemRegistry.FUNSHI_MCP_SERVER_ID,
                        command = "/custom/mcp",
                        enabled = false,
                    ),
                ),
            ),
        )
        val mergedCustom = FunshiEcosystemRegistry.mergeDiscoveredMcp(custom, home)
        assertEquals(1, mergedCustom.mcp.servers.size)
        assertEquals("/custom/mcp", mergedCustom.mcp.servers.first().command)
        assertFalse(mergedCustom.mcp.servers.first().enabled)
    }

    @Test
    fun `migra legacy docs-chatbot solo cuando destino esta vacio`(@TempDir tmp: Path) {
        val legacy = tmp.resolve("legacy-docs-chatbot")
        val target = tmp.resolve("funshi-home")
        Files.createDirectories(legacy.resolve("config"))
        Files.writeString(legacy.resolve("config/app-config.json"), "{}")
        Files.writeString(legacy.resolve("config/credentials.json"), """{"version":1,"keys":{"google":"k"}}""")

        assertTrue(FunshiEcosystemRegistry.migrateLegacyDocsChatbotIfNeeded(legacy, target))
        assertTrue(Files.isRegularFile(target.resolve("config/credentials.json")))
        // Segunda ejecucion es no-op.
        assertFalse(FunshiEcosystemRegistry.migrateLegacyDocsChatbotIfNeeded(legacy, target))
    }

    @Test
    fun `autodescubre FunshiAssets desde registry y anuncia capabilities en ai json`(@TempDir home: Path) {
        FunshiEcosystemRegistry.registerAi(home, version = "1.2.0", executable = "/opt/FunshiEngineAI")
        val aiRecord = AppJson.decodeFromString(
            FunshiToolRecord.serializer(),
            Files.readString(home.resolve("registry/ai.json")),
        )
        assertEquals(listOf("--asset-worker"), aiRecord.args)
        assertEquals("jsonl-stdio", aiRecord.transport)
        assertTrue("pixel.agent" in aiRecord.capabilities)

        val fakeAssets = Files.writeString(home.resolve("FunshiAssets"), "#!/bin/sh\n")
        Files.writeString(
            home.resolve("registry/assets.json"),
            AppJson.encodeToString(
                FunshiToolRecord(
                    schemaVersion = 1,
                    tool = "assets",
                    version = "0.2.0",
                    executable = fakeAssets.toString(),
                    command = fakeAssets.toString(),
                    args = listOf("--serve-jsonl"),
                    transport = "jsonl-stdio",
                    capabilities = listOf("pixel", "terrain"),
                ),
            ),
        )
        val discovered = FunshiEcosystemRegistry.discoverFunshiAssets(
            funshiHome = home,
            configuredPath = "",
            workingDir = home,
        )
        assertEquals(fakeAssets.toAbsolutePath().normalize(), discovered)
    }
}
