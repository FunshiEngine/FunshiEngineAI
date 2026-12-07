# Estructura del Proyecto — FunshiEngineAI

FunshiEngineAI es una aplicación de escritorio (Kotlin + Compose Multiplatform para
escritorio) que conversa con un modelo LLM local o remoto. El chat busca respuestas en
documentación indexada (RAG), deja que el modelo pida herramientas a la app, habla y
escucha (voz) y edita diagramas UML con ayuda de la IA.

Es un build Gradle con siete módulos. La regla que sostiene el diseño es que **la interfaz
es la única capa que conoce Compose**. El RAG, el agente, el LLM, la voz y los diagramas
son Kotlin puro y se prueban sin ventana.

## Árbol

```
FunshiEngineAI/
├── build.gradle.kts · settings.gradle.kts · gradle.properties
├── README.md
├── doc/                          # Documentación (ver doc/README.md)
│   ├── ARQUITECTURA.md           #   capas, módulos, flujos, concurrencia, datos, errores
│   ├── PROJECT_STRUCTURE.md      #   este archivo
│   ├── MANUAL_DE_USO.md          #   uso de la app: chat, documentación, voz, UML…
│   ├── TESTING.md                #   tests: cómo correrlos y qué reglas siguen
│   └── uml/                      #   diagramas Mermaid
├── binarios/                     # Binarios oficiales por release (llama.cpp, whisper.cpp, sherpa-onnx)
│   └── src/main/kotlin/binarios/
│       ├── Plataforma.kt         #   SO y arquitectura; Sistema (comandos y archivos, falso en tests)
│       ├── Hardware.kt           #   DetectorHardware: GPUs, drivers, CUDA, ROCm → PerfilHardware
│       ├── Releases.kt           #   API de releases de GitHub y descriptores por proyecto
│       ├── Fallos.kt             #   clasificarFallo: versión, variante, modelo, recursos, puerto…
│       ├── Registro.kt           #   installed.json: activa, anterior, pendiente, rotas
│       ├── Red.kt                #   descarga reanudable con sha256 y caché de releases
│       ├── Instalacion.kt        #   extracción, ejecutable y entorno de lanzamiento
│       └── GestorBinario.kt      #   la política: instalar, activar, validar, revertir
├── llm-api/                      # Inferencia: gateway OpenAI-compatible y llama-server local
│   └── src/main/kotlin/llm/
│       ├── api/                  #   LlmGateway, OpenAiCompatibleGateway (SSE), ToolSpec, LlmChunk
│       ├── config/               #   LlmConfig, ApiPreset, ModelPreset, ChatMessage, LlmMode
│       ├── error/                #   LlmException + LlmErrorCode (retryable)
│       ├── local/                #   LlamaSetup, LocalServerManager (proceso, puerto, health)
│       ├── catalog/              #   ModelManager, HuggingFaceDownloader
│       ├── provider/             #   Providers, ConfigRefs ({env:}/{file:}), CredentialStore
│       ├── vision/               #   ImagePrep (JPEG ≤ 1600 px, tope por proveedor)
│       └── service/              #   LlmService: une gateway y modelo local, LOCAL/REMOTE
├── voice-api/                    # Voz: audio, dictado (STT) y locución (TTS); sin ktor
│   └── src/main/kotlin/voice/
│       ├── api/ · config/ · error/   # contratos, VoiceConfig (fail-fast), VoiceException
│       ├── audio/                #   WavCodec, AudioResampler, AudioNormalizer, SilenceDetector,
│       │                         #   Microphone y Playback (javax.sound.sampled)
│       ├── net/                  #   Http (HttpClient del JDK)
│       ├── stt/ · tts/           #   motores remotos y locales; TextoParaVoz
│       ├── catalog/ · sherpa/    #   modelos de whisper.cpp y voces de sherpa-onnx
│       ├── local/                #   WhisperManager, SherpaManager (binarios)
│       ├── service/              #   VoiceService: elige motores según la config
│       └── session/              #   VoiceSession (escuchar → transcribir → hablar), LectorEnVoz
├── backend/                      # RAG, agente con herramientas, MCP y persistencia
│   └── src/main/kotlin/rag/
│       ├── config/               #   AppConfig (migraciones por configVersion), AppPaths
│       ├── retrieval/            #   Chunker, Bm25Index, KnowledgeBase, Sources
│       ├── engine/               #   RagEngine (prompt + respuesta), CitationVerifier
│       ├── agent/                #   AgentLoop, Tool, ToolRegistry, PromptToolParser,
│       │   └── tools/            #   ToolCallSanitizer, ToolPermissions; herramientas
│       ├── mcp/                  #   McpManager, McpProtocol (JSON-RPC), StdioMcpConnection
│       ├── idioma/ · perfil/     #   idioma de documentos y preguntas; perfil del asistente
│       ├── store/                #   ChatStore (config/chats.json)
│       ├── voice/                #   VoiceModelManager (catálogo y descarga de modelos de voz)
│       └── util/                 #   escritura atómica
├── uml/                          # Diagramas: modelo, Mermaid, PlantUML, layout y SVG (sin Compose)
│   └── src/main/kotlin/uml/
│       ├── model/                #   UmlDiagram sellado (clases, secuencia, estados, flujo)
│       ├── mermaid/              #   MermaidCodec: parsear tolerante, extraerMermaid
│       ├── plantuml/             #   convertirPlantUml (a Mermaid)
│       ├── layout/               #   Escena (geometría pura) y Layout
│       └── render/               #   SvgExporter
├── estructuras/                  # Estructuras de datos (árboles, colas, pilas, heap, listas)
└── frontend/                     # Interfaz Compose Desktop
    └── src/main/kotlin/app/
        ├── Main.kt               #   ventana, tamaño y posición recordados, atajos
        ├── theme/                #   AppTheme: esquema completo desde el color de acento
        ├── shell/                #   AppShell, Sidebar, ChatTreeList
        ├── core/                 #   UiState (Screen, UiMessage…), ChatTree, ChatSearch
        ├── ui/                   #   Markdown, CodeBlock, MathRender, Scrollbar
        ├── chat/                 #   ChatViewModel y sus áreas (extensiones por archivo)
        ├── screens/              #   Modelos, Motor, MCP, Ajustes, Modo voz, Assets
        └── uml/                  #   pantalla Diagramas UML: pestañas, editor, IA, contexto
```

Cada módulo tiene sus tests en `src/test/kotlin/` con el mismo paquete que el código
que prueban (ver [TESTING.md](TESTING.md)).

## Dependencias entre módulos

```mermaid
graph LR
    FRONT["frontend"] --> BACK["backend"]
    FRONT --> UML["uml"]
    FRONT --> EST["estructuras"]
    BACK -- api --> LLM["llm-api"]
    BACK -- api --> VOZ["voice-api"]
    LLM -- api --> BIN["binarios"]
    VOZ -- api --> BIN
```

`backend` expone `llm-api` y `voice-api` con `api(...)`, así el frontend los ve sin
declararlos. `uml` y `estructuras` no dependen de nadie.

## Decisiones de diseño

| Decisión | Motivo |
|---|---|
| **El ViewModel se reparte en archivos de extensiones** (`ChatEngine.kt`, `ChatVoice.kt`…) | Kotlin no tiene `partial class`. Cada área vive en su archivo y el estado sigue en un solo dueño. |
| **`voice-api` no usa ktor** | El HTTP de voz es poco y simple: el `HttpClient` del JDK alcanza, y el módulo queda liviano. |
| **`uml` no depende de Compose** | La misma `Escena` sirve para la vista previa, el SVG y el PNG, y el layout se prueba sin ventana. |
| **Binarios oficiales, no compilados** | `llama-server`, `whisper-cli` y `sherpa-onnx` se bajan de sus releases según el hardware, con una versión de respaldo. Ver [ARQUITECTURA.md § 6](ARQUITECTURA.md#6-binarios-externos). |
| **Procesos y no JNI** para los motores locales | Un fallo nativo no tumba la app, y los binarios se actualizan sin recompilar. |
| **Cliente MCP propio** | El protocolo por stdio es JSON-RPC en una línea. El cliente entra por `McpConnector`, así se puede cambiar por el SDK oficial sin tocar el resto. |
| **El modelo no elige carpetas** | Las herramientas que escriben archivos lo hacen siempre en `outputs/<chat>/`: el modelo decide sólo el nombre. |

## Directorio de trabajo (`app-home`)

En tiempo de ejecución la app guarda todo en un directorio propio. Se elige con
`-Dapp.home=…` o con `$DOCS_CHATBOT_HOME`. Si no se indica, es `~/.docs-chatbot/`.

```
app-home/
├── config/
│   ├── app-config.json      # configuración (sin claves)
│   ├── credentials.json     # claves de API por proveedor (permisos 600)
│   ├── chats.json           # árbol de chats; chats.json.bak = el guardado anterior
│   ├── perfil.md            # perfil del asistente
│   └── system_prompt.md     # prompt del sistema (editable)
├── models/
│   ├── texto/               # GGUF (y mmproj/ para visión)
│   ├── voz/                 # modelos de whisper.cpp (.bin)
│   └── voces/               # voces de sherpa-onnx
├── bin/                     # binarios oficiales: <tag>-<variante>/ + installed.json
├── outputs/<chat>/          # archivos que producen las herramientas
├── chats/<chat>/img/        # imágenes adjuntas
├── api-docs/<id>/           # documentación propia de cada motor
├── internal-docs/           # documentación local del usuario
├── data/cache/              # repos de GitHub descargados para indexar
├── uml/
│   ├── sesion/              # pestañas abiertas (sesion.txt + <id>.mmd)
│   └── historial/           # versiones anteriores (últimas 12)
└── logs/                    # llama-server.log…
```

## Multiplataforma

Compose Desktop genera instaladores nativos para Windows, Linux y macOS. Las piezas que
dependen del sistema están aisladas:

- `binarios.Plataforma` elige el asset de cada release según el SO y la arquitectura.
- En Windows, los servidores MCP `.cmd`/`.bat` se lanzan con `cmd.exe /c`.
- La locución del sistema usa `System.Speech` en Windows, `say` en macOS y `espeak-ng`
  en Linux.

Para compilar y correr hace falta el JDK 21. El plugin `foojay-resolver` lo descarga si
no está instalado.
