# Arquitectura UML - FunshiEngineAI

Documentación de arquitectura en formato UML de la app de escritorio FunshiEngineAI.
Complementa a [../ARQUITECTURA.md](../ARQUITECTURA.md) (texto) y a
[DiagramaClases.es.md](DiagramaClases.es.md) (clases).

Convenciones:
- **Idioma**: español
- **Formato**: Mermaid (diagramas directamente en Markdown)
- **Relaciones**: `-->` dependencia o llamada, `-.->` asíncrono o por callback, `==>` proceso externo

> Nota: los nombres con caracteres especiales (`.`, `()`, `/`) van entre comillas para Mermaid.

## 1. Diagrama de Capas

```mermaid
graph TD
    subgraph UI [Interfaz: frontend]
        direction LR
        SHELL["app.shell<br/>AppShell · Sidebar"]
        CHAT["app.chat<br/>ChatViewModel + áreas"]
        SCREENS["app.screens<br/>Modelos · Motor · MCP · Ajustes · Modo voz"]
        UMLUI["app.uml<br/>UmlState · pestañas · contexto"]
        RENDER["app.ui<br/>Markdown · CodeBlock · MathRender"]
    end

    subgraph APP [Aplicación: backend]
        direction LR
        ENGINE["rag.engine<br/>RagEngine · CitationVerifier"]
        AGENT["rag.agent<br/>AgentLoop · ToolRegistry · ToolPermissions"]
        MCP["rag.mcp<br/>McpManager · StdioMcpConnection"]
        RETR["rag.retrieval<br/>KnowledgeBase · Bm25Index"]
        CONF["rag.config · rag.store<br/>AppConfig · ChatStore"]
    end

    subgraph SERV [Servicios]
        direction LR
        LLM["llm-api<br/>LlmService · LlmGateway · LocalServerManager"]
        VOZ["voice-api<br/>VoiceService · VoiceSession · LectorEnVoz"]
    end

    subgraph PLAT [Plataforma]
        BIN["binarios<br/>GestorBinario · DetectorHardware"]
    end

    subgraph LIB [Bibliotecas]
        direction LR
        UMLLIB["uml<br/>parsear · construirEscena · SvgExporter"]
        EST["estructuras"]
    end

    UI --> APP
    UMLUI --> UMLLIB
    SHELL --> EST
    APP --> SERV
    SERV --> BIN
```

## 2. Diagrama de Componentes

```mermaid
graph LR
    subgraph Frontend
        VM[ChatViewModel]
        UST[UmlState]
        VMODE["Modo voz<br/>VoiceModePane"]
    end

    subgraph Backend
        RAG[RagEngine]
        LOOP[AgentLoop]
        REG[ToolRegistry]
        PERM[ToolPermissions]
        KB[KnowledgeBase]
        MCPM[McpManager]
        STORE[ChatStore]
    end

    subgraph LlmApi [llm-api]
        SVC[LlmService]
        GW[LlmGateway]
        LSM[LocalServerManager]
        MM[ModelManager]
    end

    subgraph VoiceApi [voice-api]
        VS[VoiceService]
        SES[VoiceSession]
        LEC[LectorEnVoz]
    end

    GB[GestorBinario]

    VM --> RAG
    VM --> LOOP
    VM --> STORE
    VM --> SVC
    VM --> MM
    VM --> VS
    VMODE --> VM
    UST --> GW
    RAG --> KB
    RAG --> GW
    LOOP --> GW
    LOOP --> REG
    LOOP --> PERM
    MCPM --> REG
    SVC --> GW
    SVC --> LSM
    LSM --> GB
    VS --> SES
    VS --> LEC
    VS --> GB
    PERM -.->|requestPermission| VM

    LSM ==> LLAMA["proceso llama-server"]
    VS ==> WHISPER["proceso whisper-cli"]
    VS ==> SHERPA["proceso sherpa-onnx"]
    MCPM ==> MCPS["servidores MCP (stdio)"]
    GW ==> API["API remota"]
```

## 3. Diagramas de Secuencia

### 3.1 Arranque del motor

```mermaid
sequenceDiagram
    actor U as Usuario
    participant VM as ChatViewModel
    participant KB as KnowledgeBase
    participant SVC as LlmService
    participant GB as GestorBinario
    participant LSM as LocalServerManager
    participant SRV as llama-server

    VM->>VM: boot() en segundo plano
    U->>VM: send(texto)
    VM->>VM: encola en pendingMessages
    VM->>KB: sync()
    KB-->>VM: fragmentos indexados
    VM->>SVC: start(onStatus, onSetup, onDownload)
    SVC->>SVC: validate() de LlmConfig
    alt modo LOCAL
        SVC->>SVC: descarga el GGUF si falta
        SVC->>GB: prepararArranque()
        GB-->>SVC: ejecutable (pendiente aplicada o variante del equipo)
        SVC->>LSM: start()
        LSM->>SRV: lanza en un puerto libre
        loop hasta que responde
            LSM->>SRV: GET /health
        end
        LSM->>GB: reportarExito()
    end
    SVC-->>VM: LlmGateway
    VM->>VM: RagEngine creado, ready = true
    VM->>VM: refreshMcpTools()
    VM->>VM: processPendingMessages()
    VM-)GB: buscarActualizacion() para el próximo arranque
```

### 3.2 Mensaje del chat con una herramienta

```mermaid
sequenceDiagram
    actor U as Usuario
    participant VM as ChatViewModel
    participant RAG as RagEngine
    participant AG as AgentLoop
    participant GW as LlmGateway
    participant SAN as ToolCallSanitizer
    participant PERM as ToolPermissions
    participant T as Tool

    U->>VM: send(texto)
    VM->>RAG: prepare(texto, historial, useDocs)
    RAG-->>VM: Prepared(fuentes, mensajes)
    VM->>AG: run(mensajes, ToolContext)
    loop hasta 8 rondas
        AG->>GW: chatStream(mensajes, tools)
        GW-->>AG: LlmChunk.Text
        AG-->>VM: AgentEvent.Text
        alt el modelo pide una herramienta
            GW-->>AG: ToolCall (nativo) o bloque tool_call (por prompt)
            AG->>SAN: block(texto) o args(nombre, json)
            alt JSON inválido
                SAN-->>AG: Invalid(motivo)
                AG->>AG: motivo como feedback al modelo
            else válido
                AG->>PERM: authorize(tool, args, ctx)
                PERM-->>AG: ALLOW_ONCE
                AG-->>VM: AgentEvent.ToolStart
                AG->>T: execute(args, ctx)
                T-->>AG: ToolResult.Ok(texto, artifacts)
                AG-->>VM: AgentEvent.ToolEnd
                AG->>AG: resultado como mensaje para la ronda siguiente
            end
        else texto final
            AG-->>VM: AgentAnswer(texto, herramientas)
        end
    end
    VM->>VM: persistir el chat
```

### 3.3 Permiso de una herramienta

```mermaid
sequenceDiagram
    participant AG as AgentLoop (hilo IO)
    participant PERM as ToolPermissions
    participant VM as ChatViewModel (hilo UI)
    participant D as PermissionDialog
    actor U as Usuario

    AG->>PERM: authorize(tool, argsJson, ctx)
    alt categoría NONE o ya concedida en el chat
        PERM-->>AG: ALLOW_ONCE
    else falta permiso
        PERM->>VM: ctx.requestPermission(PermissionRequest)
        VM->>D: muestra herramienta, resumen y argumentos
        U->>D: Permitir siempre / Una vez / Cancelar
        D->>VM: answerPermission(decisión)
        opt Permitir siempre
            VM->>VM: grantCategory(chat, categoría) y persiste
        end
        VM-->>PERM: decisión (CompletableDeferred)
        PERM-->>AG: ALLOW_ONCE, ALLOW_ALWAYS o DENY
    end
```

### 3.4 Modo Docs con verificación de citas

```mermaid
sequenceDiagram
    actor U as Usuario
    participant VM as ChatViewModel
    participant RAG as RagEngine
    participant KB as KnowledgeBase
    participant AG as AgentLoop
    participant CV as CitationVerifier

    U->>VM: pregunta en modo Docs
    VM->>RAG: prepare(pregunta, historial, useDocs = true)
    RAG->>RAG: idioma de la pregunta
    RAG->>KB: retrieve(consultas, k, idioma)
    KB-->>RAG: fragmentos BM25
    RAG-->>VM: Prepared(fuentes numeradas, mensajes)
    VM->>AG: run(mensajes)
    AG-->>VM: respuesta con citas [n]
    VM->>RAG: verify(respuesta, fuentes)
    RAG->>CV: verify(respuesta, fuentes)
    CV-->>VM: CitationReport (por cita: respaldada o no y por qué)
    VM->>VM: guarda el informe con el mensaje y muestra el distintivo
```

### 3.5 Un turno del Modo voz

```mermaid
sequenceDiagram
    actor U as Usuario
    participant VM as ChatViewModel
    participant SES as VoiceSession
    participant MIC as Microphone
    participant STT as SpeechToTextGateway
    participant LEC as LectorEnVoz
    participant TTS as TextToSpeechGateway

    U->>VM: Comenzar
    VM->>SES: listen()
    SES->>MIC: open()
    loop bloques de audio
        MIC-->>SES: PCM
        SES->>SES: SilenceDetector.push()
    end
    SES->>SES: AudioResampler a 16 kHz y AudioNormalizer
    SES->>STT: transcribe(clip)
    STT-->>SES: Transcription
    SES-->>VM: texto
    VM->>VM: send(texto) por el mismo camino del chat
    opt el modelo tarda más de 1,2 s
        VM->>LEC: reproducir(muletilla)
    end
    VM-->>VM: voiceAnswer completada por sendInternal()
    VM->>LEC: leer(respuesta)
    loop por frase
        LEC->>TTS: synthesize(frase siguiente)
        LEC->>LEC: reproduce la frase actual
    end
    VM->>SES: listen() del turno siguiente
```

### 3.6 Conexión de servidores MCP

```mermaid
sequenceDiagram
    participant VM as ChatViewModel
    participant M as McpManager
    participant C as McpConnector
    participant S as Servidor MCP (proceso)
    participant REG as ToolRegistry

    VM->>M: refresh()
    loop cada servidor habilitado
        M->>C: connect(server)
        C->>S: lanza el proceso (stdio)
        C->>S: initialize
        S-->>C: capacidades y versión
        C->>S: notifications/initialized
        C-->>M: McpConnection
        M->>S: tools/list
        S-->>M: descriptores
        M->>M: un McpToolAdapter por herramienta
    end
    M-->>VM: herramientas y estado por servidor
    VM->>REG: replaceOrigin(MCP, herramientas)
```

### 3.7 Generar un diagrama UML con contexto

```mermaid
sequenceDiagram
    actor U as Usuario
    participant S as UmlState
    participant P as PanelCarpeta
    participant GW as LlmGateway
    participant D as DocumentoUml

    U->>S: Contexto (carpeta)
    S->>S: recorrerCarpeta() y elegirDeCarpeta() en IO
    alt la carpeta no entra entera
        S->>P: abre el panel con todo marcado
        U->>P: desmarca archivos o toca Truncar
        U->>P: Aplicar
        P->>S: aplicarPanelCarpeta()
        S->>S: relee lo marcado y reemplaza el chip
    end
    U->>S: Generar con una instrucción
    S->>S: doc = pestaña activa
    S->>GW: chat(sistema, contexto + pedido) con timeout de 120 s
    GW-->>S: respuesta
    S->>S: extraerMermaid() y parsear()
    alt hay un diagrama válido y la pestaña sigue abierta
        S->>S: archiva el texto anterior en historial
        S->>D: editar(texto, ahora, forzar = true)
    else no
        S->>S: aviso y el editor no se toca
    end
```

## 4. Diagramas de Estados

### 4.1 Modo voz

```mermaid
stateDiagram-v2
    [*] --> INACTIVA
    INACTIVA --> LISTO: startVoiceMode()
    INACTIVA --> ERROR: falta motor de dictado o de locución
    LISTO --> ESCUCHANDO: Comenzar
    ESCUCHANDO --> PENSANDO: silencio detectado y texto transcrito
    ESCUCHANDO --> ESCUCHANDO: no se entendió nada
    PENSANDO --> HABLANDO: llega la respuesta
    PENSANDO --> ESCUCHANDO: Interrumpir
    HABLANDO --> ESCUCHANDO: terminó de leer
    HABLANDO --> ESCUCHANDO: Interrumpir
    ESCUCHANDO --> ERROR: micrófono o transcripción fallan
    HABLANDO --> ERROR: locución falla
    ERROR --> LISTO: Reintentar
    LISTO --> [*]: Salir
    ESCUCHANDO --> [*]: Salir
    PENSANDO --> [*]: Salir
    HABLANDO --> [*]: Salir
```

### 4.2 Versión de un binario (GestorBinario)

```mermaid
stateDiagram-v2
    [*] --> SinInstalar
    SinInstalar --> Activa: prepararArranque() baja la variante del equipo
    Activa --> Validada: reportarExito()
    Validada --> ConPendiente: buscarActualizacion() baja una versión nueva
    ConPendiente --> Activa: próximo arranque (la anterior queda de respaldo)
    Activa --> Rota: reportarFallo() por culpa de la versión
    Rota --> Activa: vuelve a la anterior o baja una más vieja
    Activa --> VarianteDescartada: fallo de la variante de GPU
    VarianteDescartada --> Activa: baja la siguiente variante del mismo tag
    Activa --> Activa: fallo ajeno (modelo, memoria, puerto)
```

### 4.3 Pestaña de Diagramas UML

```mermaid
stateDiagram-v2
    [*] --> Guardada: Abrir un .mmd
    [*] --> SinArchivo: Nuevo, del chat o del historial
    Guardada --> Editada: escribir, deshacer o IA
    SinArchivo --> Editada: escribir, deshacer o IA
    Editada --> Guardada: Guardar (Ctrl+S)
    SinArchivo --> Guardada: Guardar como
    Editada --> Cerrando: cerrar (x o Ctrl+W)
    Cerrando --> Editada: Cancelar
    Cerrando --> [*]: Guardar y cerrar
    Cerrando --> [*]: Cerrar sin guardar (el texto va al historial)
    Guardada --> [*]: cerrar
    SinArchivo --> [*]: cerrar (sin cambios)
```

### 4.4 Panel de una carpeta de contexto

```mermaid
stateDiagram-v2
    [*] --> NoEntra: la carpeta recién agregada no entra entera
    [*] --> Entra: doble clic en el chip
    NoEntra --> NoEntra: marcar más archivos
    NoEntra --> Entra: desmarcar archivos o Truncar
    Entra --> NoEntra: marcar archivos de más
    Entra --> Aplicado: Aplicar
    NoEntra --> Cancelado: Cancelar
    Entra --> Cancelado: Cancelar
    Aplicado --> [*]: "Contexto truncado" o carpeta completa
    Cancelado --> [*]: queda lo que ya estaba cargado
```

## 5. Diagramas de Flujo

### 5.1 Indexación de la documentación

```mermaid
flowchart TD
    A["KnowledgeBase.sync()"] --> B{Fuentes}
    B -->|githubSources| C["GithubDocsSource<br/>zipball a data/cache"]
    B -->|internal-docs| D["LocalDocsSource"]
    B -->|api-docs del motor activo| E["LocalDocsSource"]
    C --> F["Documentos .md .txt .rst .adoc"]
    D --> F
    E --> F
    F --> G["Idioma por sufijo (.en.md) o contenido"]
    G --> H["Chunker<br/>fragmentos con solapamiento"]
    H --> I["Bm25Index"]
    I --> J["retrieve(consulta, k, idioma)"]
```

### 5.2 Sanitizado de una llamada a herramienta

```mermaid
flowchart TD
    A["Texto de la llamada"] --> B["Quitar fences y texto alrededor"]
    B --> C["Recortar al objeto JSON externo"]
    C --> D{"¿Parsea en modo leniente?"}
    D -->|no| X["Invalid(motivo)"]
    D -->|sí| E{"¿Tiene tool o name y arguments?"}
    E -->|sólo arguments con nombre afuera| F["Envolver"]
    F --> G["SanitizedToolCall válido"]
    E -->|sí| G
    E -->|no| X
    X --> Y["Feedback al modelo y reintento (hasta 2)"]
```

## 6. Diagrama de Despliegue (procesos e hilos)

```mermaid
graph TB
    subgraph JVM [Proceso de la app: JVM 21]
        EDT["Hilo de Swing / Dispatchers.Main<br/>Compose, estado, diálogos"]
        IO["Dispatchers.IO<br/>red, disco, audio, procesos"]
        MCPR["Lectores por servidor MCP<br/>stdout y stderr"]
    end

    LLAMA["llama-server<br/>HTTP en localhost, puerto libre"]
    WHISPER["whisper-cli<br/>un proceso por transcripción"]
    SHERPA["sherpa-onnx-offline-tts<br/>un proceso por síntesis"]
    MCPS["Servidores MCP<br/>procesos hijos por stdio"]
    API["API remota<br/>OpenAI-compatible"]
    GH["GitHub y Hugging Face<br/>releases, modelos, documentación"]
    TEX["pdflatex / xelatex"]

    IO ==> LLAMA
    IO ==> WHISPER
    IO ==> SHERPA
    IO ==> TEX
    MCPR ==> MCPS
    IO -->|HTTPS| API
    IO -->|HTTPS| GH
```

## 7. Dependencias Externas

| Dependencia | Uso | Dónde |
|---|---|---|
| Compose Multiplatform (Desktop) + Material 3 | Interfaz | `frontend` |
| kotlinx-coroutines (+ swing) | Concurrencia | todos |
| kotlinx-serialization-json | Config, chats, JSON-RPC, tool calls | todos |
| ktor-client (CIO) | HTTP con streaming SSE al LLM y descargas | `llm-api` |
| `HttpClient` del JDK | HTTP de voz, fuentes de documentación y herramientas web | `voice-api`, `backend` |
| `javax.sound.sampled` | Micrófono y reproducción | `voice-api` |
| JLaTeXMath | Matemática del chat | `frontend` |
| llama.cpp (`llama-server`) | Inferencia local | proceso |
| whisper.cpp (`whisper-cli`) | Dictado local | proceso |
| sherpa-onnx (`sherpa-onnx-offline-tts`) | Voces neuronales locales | proceso |
| TeX Live o MiKTeX (opcional) | `latex_compile` | proceso |
| JUnit 5 | Tests | todos |

## 8. Patrones de Diseño Identificados

| Patrón | Dónde | Para qué |
|---|---|---|
| Fachada | `LlmService`, `VoiceService` | Elegir motor local o remoto según la config sin que la UI lo sepa |
| Estrategia | `LlmGateway`, `SpeechToTextGateway`, `TextToSpeechGateway`, `SearchProvider` | Motores intercambiables |
| Adaptador | `McpToolAdapter` | Una herramienta MCP se ve como una `Tool` propia |
| Cadena de responsabilidad | `ChainSearchProvider` | DuckDuckGo y, si no responde, Wikipedia |
| Observador | `MutableState` de Compose, `AgentEvent` | La UI se recompone con cada cambio o evento |
| Puerta única | `ToolPermissions.authorize()` | Todos los permisos se deciden en un lugar |
| Comando con deshacer | `PilaDeshacer` | Historial de la pestaña UML agrupado por palabra |
| Plantilla de política | `GestorBinario` + `DescriptorRelease` | Misma política de versiones para tres binarios |
| Extensiones como clases parciales | `ChatViewModel` + `Chat*.kt` | Un dueño del estado, un archivo por área |
