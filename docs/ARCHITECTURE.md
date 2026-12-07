# Arquitectura de FunshiEngineAI

## Visión General

FunshiEngineAI es una aplicación de escritorio (Compose Multiplatform / Desktop) para chat RAG
(Retrieval-Augmented Generation) con modelos LLM locales o remotos, que además puede dar
**herramientas** al modelo (tool calling) y **renderizar** markdown y código.

La arquitectura sigue principios de **separación de responsabilidades** (paquetes por área),
**reactividad** (Compose + `MutableState`), **fail-fast** (config validada antes de tocar red o
procesos) y **tolerancia a la entrada del modelo** (el bucle de herramientas repara y reintenta en
lugar de fallar).

---

## Módulos del Proyecto

```
FunshiEngineAI/
├── frontend/          # UI Compose Desktop (Kotlin)
├── backend/           # Motor RAG + bucle de tool calling
├── llm-api/           # Capa de inferencia LLM (local + remoto)
├── voice-api/         # Capa de voz: audio + dictado (STT) + locución (TTS)
├── uml/               # Diagramas UML: modelo, Mermaid/PlantUML, layout, escena y SVG
├── estructuras/       # Estructuras de datos reutilizables (árboles, colas, pilas)
└── app-home/          # Directorio de trabajo en tiempo de ejecución (config, modelos, logs, docs)
```

Dependencias (una sola dirección, sin ciclos):

```
frontend  ──►  backend  ──►  llm-api
    │              └─────►  voice-api
    ├─────►  estructuras
    └─────►  uml (Kotlin puro, sin Compose)
```

`backend` expone `llm-api` y `voice-api` con `api(...)`, así que el frontend los ve sin
declararlos dos veces. `estructuras` y `uml` son bibliotecas independientes; la primera la usa
el frontend para el árbol de chats y la segunda para dibujar/exportar diagramas.

---

## Mapa de paquetes

Cada módulo agrupa su código en sub-paquetes por responsabilidad. Los nombres de archivo y de
paquete cuentan la historia: no hace falta buscarlos en un mapa mental de "frontend".

### `binarios` — binarios oficiales por release (P1)

| Archivo | Contenido |
|---------|-----------|
| `Plataforma.kt` | SO y arquitectura; `Sistema` (comandos y archivos, falso en tests) |
| `Hardware.kt` | `DetectorHardware`: GPUs (vulkaninfo, lspci, ICD), driver NVIDIA, runtime CUDA, ROCm → `PerfilHardware` |
| `Releases.kt` | API de releases de GitHub; `DescriptorLlama` y `DescriptorWhisper`: variantes posibles por equipo y assets de cada una |
| `Fallos.kt` | `clasificarFallo`: ¿el fallo es culpa de la versión (binario), de la variante de GPU, del modelo, de recursos, del puerto o de la config? |
| `Registro.kt` | `installed.json` con rutas relativas: activa, anterior, pendiente, rotas y variantes descartadas |
| `Red.kt` | descarga reanudable con verificación sha256; caché de releases |
| `Instalacion.kt` | extracción (`tar`), búsqueda del ejecutable, entorno de lanzamiento (`LD_LIBRARY_PATH` / `PATH`) |
| `GestorBinario.kt` | la política: instalar, aplicar la pendiente al arrancar, validar, revertir, marcar rotas, cambiar de variante |

Política (la misma para llama.cpp y whisper.cpp):

- **Variante según el equipo**, detectado **antes** de descargar: llama.cpp en Linux prueba
  `cuda-13` / `cuda-12` (según el driver NVIDIA), `vulkan`, `rocm` y `cpu`; whisper.cpp en Linux
  sólo publica `cpu` (en Windows también `cuda-12`). Se puede fijar a mano (`llm.llamaVariante`,
  `voice.stt.whisperVariante`).
- **Actualizaciones en el siguiente arranque**: con el motor ya andando se busca una versión
  nueva y se descarga como *pendiente*; el próximo arranque la activa y guarda la anterior como
  respaldo (sólo si había arrancado bien alguna vez).
- **Fallo propio de la versión** (librerías que faltan, instrucción ilegal, segfault sin otra
  causa…): se marca **rota**, se vuelve a la anterior y nunca se reinstala ni se guarda como
  respaldo; cuando sale la siguiente, la reemplaza. Si la rota era la única, se baja una
  versión **más vieja** (hasta 5 hacia atrás).
- **Fallo de la variante de GPU** (sin dispositivo Vulkan, driver CUDA viejo): se descarta la
  variante en este equipo y se baja la siguiente (p. ej. `cpu`) del mismo tag.
- **Fallo ajeno** (modelo roto, memoria, puerto, opciones): no se toca la versión.
- **Fallo dudoso**: se prueba la anterior; si ella sí arranca, la nueva queda rota.
- llama.cpp publica todos sus builds como *prerelease* y whisper.cpp sus `bNNNN` con binarios:
  para esos repos se aceptan (`DescriptorRelease.aceptaPrerelease`); los borradores nunca.

### `llm-api` — capa de inferencia

| Paquete | Contenido |
|---------|-----------|
| `llm.api` | `LlmGateway` (interfaz), `OpenAiCompatibleGateway` (SSE), `ToolSpec`, `LlmChunk` |
| `llm.config` | `LlmConfig`, `ApiPreset`, `ModelPreset`, `ChatMessage`, `LlmMode` |
| `llm.error` | `LlmException`, `LlmErrorCode` (errores tipados con código y `retryable`) |
| `llm.local` | `LlamaSetup` (gestor del `llama-server` oficial y su progreso), `LocalServerManager` (proceso, puerto, health, reintento con otra versión) |
| `llm.catalog` | `ModelManager`, `HuggingFaceDownloader`, entradas de catálogo (`ModelEntry`, `HfGgufFile`…) |
| `llm.service` | `LlmService`: fachada que une gateway + modelo local y decide LOCAL/REMOTE; `remoteGateway` arma cualquier gateway remoto con la clave del proveedor |
| `rag.idioma` | `Idioma`: idioma de un documento (sufijo `.en.md`…) y de una pregunta (alfabeto + palabras funcionales); idioma fijo de la conversación |
| `rag.perfil` | `Perfil` + `PerfilConfig`: capa de identidad (Silvy) desde `config/perfil.md`; `RagEngine` la antepone al prompt de cada modo |
| `llm.vision` | `ImagePrep`: JPEG de lado ≤ 1600 px recomprimido hasta el tope del proveedor, girar 90°, data URL |
| `llm.provider` | `Providers` (catálogo, proveedor por URL, id de clave), `ConfigRefs` (`{env:}`/`{file:}`), `CredentialStore` (`config/credentials.json`, 600, una clave por proveedor, enmascarado) |

`ToolSpec` vive en `llm-api` (y no en `backend`) porque es el gateway quien serializa el catálogo
en el request `tools[]`; la dependencia va en un solo sentido.

### `backend` — RAG y agente

| Paquete | Contenido |
|---------|-----------|
| `rag.config` | `AppConfig`, `AppPaths`, `RagConfig`, perfiles de color, `ToolsConfig`/`OutputsConfig`/`LatexConfig` (F7), `AppConfig.voice` + `AppConfig.resolvedVoice()` (V1) |
| `rag.store` | `ChatStore`: persistencia del árbol de chats (`config/chats.json`) |
| `rag.retrieval` | `Chunker`, `Bm25Index`, `KnowledgeBase`, `Sources`, modelos de documento |
| `rag.engine` | `RagEngine`: arma el prompt (system + contexto + historial) y responde; `CitationVerifier` (F9): comprueba las citas de la respuesta contra sus fuentes |
| `rag.agent` | Tool calling: `Tool`, `ToolResult`, `ToolContext`, `ToolRegistry`, `AgentLoop`, `PromptToolParser`, `ToolCallSanitizer`, `ToolPermissions`, `tools/GetTimeTool`, `tools/FileTools`, `tools/WebTools`, `tools/LatexTool` |
| `rag.mcp` | MCP (F7/F8): `McpConnection` (contrato), `McpToolAdapter`, `McpManager`, `McpConfig`, `McpProtocol` (JSON-RPC), `McpStdioClient` (cliente por stdio) |
| `rag.voice` | `VoiceModelManager`: catálogo, descarga y activación de los **modelos de voz** (los `.bin` de whisper.cpp). Vive en el backend porque es el módulo que ve `llm-api` (el downloader) **y** `voice-api` (los tipos) |

### `voice-api` — capa de voz

| Paquete | Contenido |
|---------|-----------|
| `voice.api` | Contratos: `AudioFormat`, `AudioClip`, `Transcription`, `SpeechToTextGateway`, `TextToSpeechGateway`, `TtsOptions` |
| `voice.config` | `VoiceConfig`, `SttConfig`, `TtsConfig`, `CaptureConfig` y sus `validate()` (fail-fast) |
| `voice.error` | `VoiceException`, `VoiceErrorCode` (errores tipados con código y `retryable`, como los del LLM) |
| `voice.audio` | `WavCodec` (WAV PCM 16), `AudioResampler` (downmix + remuestreo con filtro box, puro), `AudioNormalizer` (pico a ~-3 dBFS, puro), `SilenceDetector` (RMS y piso de ruido, puro), `Microphone`/`Playback` (captura y reproducción con `javax.sound.sampled`) |
| `voice.net` | Cliente HTTP del JDK (el módulo **no** depende de ktor) |
| `voice.stt` | `OpenAiSpeechToText` (API compatible con OpenAI), `WhisperCliSpeechToText` (whisper.cpp local) |
| `voice.tts` | `OpenAiTextToSpeech` (API compatible con OpenAI), `SystemTextToSpeech` (motor del sistema), `SherpaTextToSpeech` (sherpa-onnx local), `TextoParaVoz` (limpieza y troceado en frases) |
| `voice.catalog` | `VoiceModelPreset` (catálogo de modelos de voz), `VoiceModelEntry`, `VoiceModels` (qué archivos son modelos de voz y catálogo por defecto) |
| `voice.sherpa` | `CatalogoVoces` (Kokoro + Piper en español, puro) y `GestorVoces` (descarga/extracción/borrado de voces) |
| `voice.local` | `WhisperManager` y `SherpaManager`: binarios oficiales `whisper-cli` y `sherpa-onnx-offline-tts` (propio, oficial de `binarios` o del PATH) |
| `voice.service` | `VoiceService`: fachada que elige los motores según la config (equivalente a `llm.service.LlmService`) |
| `voice.session` | `VoiceSession`: el ciclo escuchar → transcribir → hablar; `LectorEnVoz`: lectura por frases |

El módulo **no depende de ktor**: el HTTP es el `HttpClient` del JDK, igual que en
`rag/retrieval/Sources.kt`.

### `uml` — diagramas (P10)

| Paquete | Contenido |
|---------|-----------|
| `uml.model` | `UmlDiagram` sellado: `ClassDiagram`, `SequenceDiagram`, `StateDiagram`, `FlowDiagram`; relaciones UML tipadas, estereotipos, multiplicidades, marcos/ramas/notas |
| `uml.mermaid` | `MermaidCodec`: `parsear` tolerante (errores por línea en `AdvertenciaMermaid`), `extraerMermaid` (primer bloque de un Markdown), `esLenguajeUml`, `tipoDeCabecera` |
| `uml.plantuml` | `convertirPlantUml`: conversión best-effort de clases, secuencia y estados a Mermaid |
| `uml.layout` | `Escena`/`Caja`/`Texto`/`Linea`/`Marco`/`Nota`/`LineaVida` (geometría pura, sin Compose) y `Layout`: capas por herencia/parentesco, columnas y filas de secuencia, rutas por canal para aristas que saltean capas |
| `uml.render` | `SvgExporter`: serializa la escena a SVG (paleta clara, marcadores UML, XML escapado) |

El frontend consume la misma `Escena` para pintar la vista previa, exportar SVG y renderizar PNG,
así que las tres salidas comparten medida y no se desincronizan. `:uml` no depende de Compose,
ktor ni del backend, y se testea headless.

### `frontend` — UI

| Paquete | Contenido |
|---------|-----------|
| `app` | `Main` (ventana: icono del gatito, tamaño/posición recordados, mínimo 900x600, atajos) |
| `app.theme` | `AppTheme`: esquema claro/oscuro completo derivado del acento (superficies neutras, contraste WCAG comprobado en `ThemeTest`), tipografía y formas |
| `app.shell` | `AppShell` (barra lateral + pantalla activa, banners globales), `Sidebar` (nuevo chat, buscador, árbol, navegación; colapsable con punto de estado del motor y sin marca duplicada: logo y título viven en la ventana), `ChatTreeList` (árbol de chats: drag & drop, menú contextual, búsqueda; la fila activa sólo se resalta en la pantalla del chat), `ShellUi` (atajos Ctrl+B/N/K) |
| `app.core` | Tipos compartidos: `UiState.kt` (`Screen`, `UiMessage`, `UiToolCall`, `UiProgress`), `ChatTree.kt` (`ChatNode`, `ChatRow`, `ChatTree`), `ChatSearch.kt` (`ChatSearchHit`, plegado con mapa de índices, tokens, snippets), `ModelKinds.kt` (`ModelCatalogKind` y qué repos/modelos son de voz) |
| `app.ui` | Render de contenido: `Markdown.kt` (parser + `MarkdownText`), `CodeBlock.kt` (resaltado, copiar, guardar y **Abrir en UML** en bloques mermaid/plantuml), `MathRender.kt` (F5: TeX → imagen con JLaTeXMath), `Scrollbar.kt` (scrollbar con el color del tema y control por teclado) |
| `app/chat` | La pantalla de chat: `ChatViewModel` + áreas, `ChatCommands`, `ChatMessages`, `ChatPane` (cabecera, mensajes centrados, estado vacío), `ModelSelector` (cambio rápido de modelo), `MessageBubble`, `ToolCallCard`, `ComposerBar`, `ChatScrollbarAdapter`, `LoadingPane`, `ChatTools` (F7), `ChatVoice` + `VoiceBar` (V1), `ChatVoiceModels` (V2), `ChatUml` (P10: abre un bloque en la pantalla UML) |
| `app.uml` | Pantalla de diagramas (P10): `UmlState` (texto, plantillas, abrir/guardar/descargar, generar/corregir con IA), `UmlScreen` (barra, editor y vista previa), `UmlPreview` (pintor de la `Escena`, navegación con zoom/arrastre y `renderPng` con `renderComposeScene` + Skia) |
| `app.screens` | `ModelsScreen` (catálogos de texto y de voz), `ApisScreen`, `McpScreen` (P11: conexiones MCP), `SettingsPane`, `SettingsComponents`, `ToolsSettings` (F7), `VoiceSettings` (V1), `VoiceModePane` + `GatitoAvatar` (P7), `AssetsScreen` (P10: placeholder) |

---

## Tool calling: el modelo pide acciones a la app

El bucle vive en `rag.agent.AgentLoop` y funciona igual en los dos motores, cambiando sólo **cómo
llegan** las llamadas.

### Modo nativo (REMOTE, API compatible con OpenAI)

1. `AgentLoop` pasa el catálogo (`List<ToolSpec>`) al gateway.
2. `OpenAiCompatibleGateway` lo manda en el body (`tools[]`) y acumula los `delta.tool_calls`
   fragmentados del SSE; emite un `LlmChunk.ToolCall` por llamada, ya completa.
3. La UI la ve como `ToolCallCard` ("Ejecutando…") mientras corre la herramienta.

### Modo por prompt (LOCAL, Phi-4-mini en llama-server)

El servidor local no entiende `tools[]`, así que el catálogo se inyecta en el system prompt con un
protocolo de bloque delimitado:

````
```tool_call
{"tool":"nombre","arguments":{...}}
```
````

`PromptToolParser` es incremental (line-buffered): recognise el bloque en cuanto llega y **lo
retira del texto visible** durante el streaming, de modo que el usuario nunca ve el JSON.

### Reparación y reintentos (el sanitizador)

La salida del modelo llega sucia. `ToolCallSanitizer` (puro, sin I/O ni estado) intenta, en orden:

1. Quitar fences y texto alrededor del bloque.
2. Recortar al objeto JSON externo (`{ … }`).
3. Parsear con JSON leniente (`ignoreUnknownKeys`, `isLenient`).
4. Validar la forma `{"tool"|"name", "arguments"}` (yenvolver `{"arguments":{…}}` si el nombre
   vino fuera).

Si todo falla devuelve `SanitizedToolCall.Invalid(reason)`, y **ese motivo vuelve al modelo como
feedback**: el bucle consume la ronda, lo reintenta y sigue.

### Reglas del bucle

| Regla | Comportamiento |
|-------|----------------|
| Nunca propagar errores transitorios | JSON roto, herramienta desconocida o fallo al ejecutar **consumen un intento** y generan feedback para el modelo; se devuelve lo acumulado. |
| La cancelación externa sí se propaga | El botón "Detener" corta la corrutina: `CancellationException` no se traga. |
| Topes | Máx. 8 rondas modelo+herramienta; 2 reintentos de sanitización; 3 fallos de herramienta consecutivos. |
| Nunca perder el texto | Si el bucle se agota, se devuelve el texto visible hasta ese punto. |

### RAG + herramientas

`RagEngine.prepare()` separa la construcción del contexto (system prompt + chunks recuperados +
historial) de la ejecución. El `AgentLoop` reutiliza esos mensajes y agrega sus rondas. El modo
DOCS sigue exigiendo fuentes: una respuesta sin citas no se entrega como si estuviera respaldada.

### Verificación de citas (F9)

El system prompt dice "respondé sólo con el contexto", pero eso es una instrucción blanda: un
modelo chico puede parafrasear, exagerar o inventar. `rag.engine.CitationVerifier` lo convierte
en una comprobación programática y **determinista** (sin modelo, sin red):

| Criterio | Qué exige | Por qué |
|----------|-----------|---------|
| Literal | El fragmento citado aparece en la fuente | El caso normal. |
| Sin detalles inventados | Los nombres propios y los números (2+ dígitos) del fragmento aparecen en la fuente | Separa la paráfrasis de la invención ("DirectX 12" vs "Vulkan"). |
| Paráfrasis | ≥ 50% de las palabras significativas del fragmento aparecen en la fuente | Acepta parafrasis honestas; admite plurales y variaciones de verbo. |

`RagEngine.verify(respuesta, fuentes)` devuelve un informe por cita (`CitationCheck`: fragmento,
fuente, respaldada o no y por qué) y un resumen (`CitationReport`: válidas, desconocidas, fuentes
sin usar). La UI lo llama al terminar cada respuesta en modo Docs y muestra el distintivo
("Citas verificadas (n)" o cuántas quedan sin respaldo). El resultado se guarda con el mensaje
(`StoredCitation`) para que siga visible al reabrir el chat.

---

## Render de markdown y código (F2)

`app.ui` tiene su propio render, sin dependencias externas:

- **`Markdown.kt`**: `parseMarkdown(src)` devuelve un árbol de `MdNode` (`Heading`, `Paragraph`,
  `Bullets`, `Code`, `Quote`, `Table`, `Divider`) y `MarkdownText` lo pinta con `AnnotatedString`.
  Los estilos en línea (`**negrita**`, `` `código` ``, `[enlace](url)`) se resuelven en
  `buildInlineAnnotated`.
- **`CodeBlock.kt`**: bloque de código con su propio tokenizador y resaltado por lenguaje, botón
  de **copiar** y **guardar como…** con la extensión real del lenguaje (`.py`, `.kt`, `.cpp`,
  `.glsl`, `.html`, `.css`, `.js`, `.json`, `.rs`…) y diálogo `JFileChooser` en el EDT de Swing.
- En `ChatPane`, las respuestas del modelo se renderizan con `MarkdownText`; los mensajes del
  usuario siguen siendo texto plano.

---

## Permisos de herramientas (F3)

### Regla

El permiso es **por categoría**, está **apagado por defecto** y se concede **por chat**. Cada
herramienta declara su `ToolCategory` (`NONE`, `FILES`, `WEB`, `MCP`); `NONE` significa "sin
efecto externo" (la hora, por ejemplo) y nunca pregunta nada.

### La puerta única

`rag.agent.ToolPermissions.authorize(tool, argsJson, ctx)` es el **único** lugar donde se decide si
una herramienta corre:

```text
categoría NONE              -> ALLOW_ONCE (pasa)
categoría ya concedida      -> ALLOW_ONCE (pasa)
categoría no concedida      -> ctx.requestPermission(PermissionRequest(...))
                                -> ALLOW_ONCE | ALLOW_ALWAYS | DENY
```

`ToolContext` lleva lo que la puerta necesita: `chatId`, `outputsDir`,
`grantedCategories` y el callback `requestPermission`. `PermissionRequest` lleva la herramienta, la
categoría, un resumen legible (`Tool.describeCall(args)`) y los argumentos crudos, que la UI
muestra para que la decisión sea informada.

### Del backend a la UI

El bucle corre en una corrutina de I/O y la UI vive en el hilo de Swing, así que el diálogo se
resuelve con un `CompletableDeferred`:

```text
AgentLoop (hilo I/O)  --authorize()-->  ToolContext.requestPermission
        |                                        |
        |                          app.chat.askPermission(req)
        |                          (salta a Dispatchers.Main y espera)
        v                                        v
   PermissionDecision            PermissionDialog (AlertDialog)
   (vuelve por el deferred)      -> answerPermission(decision)
```

"Permitir siempre" además concede la categoría en ese chat (`grantCategory`), que persiste el
estado. Si la generación se cancela con el diálogo abierto, `askPermission` limpia el estado en
`NonCancellable` y la cancelación se propaga: nunca queda un diálogo colgado.

### Denegación

| Situación | Comportamiento |
|-----------|----------------|
| Primera denegación | El modelo recibe el feedback ("el usuario NO autorizó la herramienta, no la vuelvas a pedir") y sigue conversando. **No** cuenta como error de herramienta. |
| El modelo insiste | La segunda llamada se deniega **automáticamente** (no se repite el diálogo) y el bucle corta. |

### Estado por chat

El estado vive en el nodo del chat: `StoredNode.grantedCats` en `config/chats.json` (y
`ChatNode.Chat.grantedCats` en memoria). Los chats viejos, sin el campo, arrancan sin permisos
concedidos. Comandos: `/permitir-archivos`, `/permitir-web`, `/permitir-mcp`, `/revocar-*` y
`/permisos`. La cabecera del chat muestra **"Permisos: …"**.

---

## Herramientas de archivos y adjuntos (F3)

### Dónde se escriben

`create_file` y `download_url` escriben **siempre** dentro de
`app-home/outputs/<chat-id>/`. El modelo decide el **nombre**, nunca la carpeta: el nombre se
valida (sin separadores, sin `..`, no empieza con punto, extensión en lista blanca) y la ruta final
se normaliza y se comprueba contra el directorio.

| Herramienta | Qué hace | Topes |
|-------------|----------|-------|
| `create_file` | Escribe un archivo de texto o código (`.py`, `.kt`, `.cpp`, `.glsl`, `.html`, `.css`, `.js`, `.json`, `.rs`…) | 5 MB, nombre ≤ 120 caracteres |
| `download_url` | Descarga una URL `http/https` a la carpeta del chat | 50 MB, timeout de 5 min, `Content-Length` comprobado |

`download_url` escribe primero en `<archivo>.part` y mueve al final (atómico), con un `Mutex` por
ruta para que dos descargas al mismo archivo no se pisen. El nombre sale del `Content-Disposition`
o de la URL; si falta la extensión, se deduce del `Content-Type`. La red usa el `HttpClient` del
JDK, igual que `rag/retrieval/Sources.kt` (el backend no depende de Ktor).

### Del archivo a la burbuja

```text
ToolResult.Ok(artifacts = [Artifact])
    -> AgentEvent.ToolEnd(... artifacts)
    -> ExecutedTool(... artifacts)
    -> UiMessage.attachments (UiAttachment)
    -> StoredMessage.attachments (StoredAttachment)  [config/chats.json]
    -> AttachmentCard: Abrir (Desktop) | Guardar (JFileChooser, hilo de Swing)
```

`AttachmentCard` muestra ícono, nombre, tamaño y tipo MIME; **Abrir** lo lanza con la aplicación
del sistema y **Guardar…** copia el archivo donde elija el usuario.

---

## Herramientas web (F4)

Las dos herramientas web son de la categoría `WEB`: piden permiso como las de
archivos (apagado por defecto, se concede por chat con `/permitir-web`).

| Herramienta | Qué hace | Topes |
|-------------|----------|-------|
| `web_search(query)` | Busca en la web y devuelve hasta 8 resultados (título, URL, fragmento, motor) | 3 intentos, timeout 20 s |
| `web_fetch(url)` | Trae una página y la devuelve como texto legible (título, URL final, texto) | 2 MB, timeout 20 s |

### Motores de búsqueda

`web_search` no habla con ningún motor concreto: usa el contrato `SearchProvider`
(`backend/rag/agent/tools/WebTools.kt`), así que agregar otro motor es escribir
una clase más.

| Implementación | Motor | Rol |
|----------------|-------|-----|
| `DuckDuckGoProvider` | `html.duckduckgo.com` + API de instant answer | Principal, sin clave |
| `WikipediaProvider` | API de Wikipedia (`es` y `en`) | Respaldo, sin clave |
| `ChainSearchProvider` | — | Encadena: gana el primero que responda |

DuckDuckGo no publica una API sin clave y su HTML tiene un control anti-bot: a
veces contesta con una página de verificación (HTTP 202) en lugar de
resultados. El proveedor lo sortea en tres pasos:

1. **Preparar** el cliente: una visita a la portada (una sola vez) y un cookie
   jar en memoria, para que el servidor vea una sesión normal.
2. **Reintentar**: si llega la verificación, espera 800 ms y vuelve a pedir
   (hasta 3 intentos). La verificación es intermitente.
3. **Respaldar**: si aun así no hay nada, la API de instant answer (JSON, mucho
   más permisiva).

Si tampoco eso sirve, la cadena pasa a Wikipedia: la herramienta **siempre**
responde y cada resultado lleva su `source`, para que el modelo sepa de qué
motor salió. Los anuncios patrocinados (`duckduckgo.com/y.js`) se descartan.

### De HTML a texto

`web_fetch` no usa un parser de navegador: saca `script`, `style`, `noscript`,
`svg` y `head`, convierte los bloques en saltos de línea, resuelve las
entidades HTML (Latin-1, puntuación, símbolos y griegas, más las numéricas) y
recorta. La decodificación de entidades es de **una sola pasada**: `&amp;lt;`
queda `&lt;`, no `<`.

Si la respuesta es un **binario** (PDF, imagen), la herramienta no devuelve
basura: avisa que use `download_url`, que lo baja y lo deja como adjunto.

---

## Matemática y LaTeX (F5)

F5 tiene dos partes independientes: dibujar la matemática en el chat y
convertir un documento LaTeX en PDF.

### F5a — La matemática se dibuja (frontend)

`app.ui.MathRender` (`frontend/app/ui/MathRender.kt`) renderiza una fórmula
TeX a un `BufferedImage` **en memoria** con **JLaTeXMath 1.0.7** (Java puro:
no hace falta TeX instalado, ni red, ni escribir a disco). La imagen sale en
negro y se recolorea al `onSurface` del tema, para que se lea en claro y en
oscuro.

El flujo dentro del render de markdown es:

```text
Markdown.kt  parseMarkdown(src)
    -> MdNode.Math(latex, display)        (nodo nuevo, F5)
    -> buildAnnotatedWithMath()            (inline: appendInlineContent + Placeholder)
    -> MathRender.render(latex, display)   (imagen)
    -> ImageBitmap / DrawScope
```

`MathRender.splitMath` decide qué es fórmula y qué es texto. Las reglas
existen para no romper la prosa ni el streaming:

| Entrada | Resultado |
|---------|-----------|
| `$x^2$` | fórmula inline |
| `$$x^2$$` | fórmula de display |
| `$5 y $10` | texto (el `$` de cierre no puede ir seguido de dígito) |
| `` `$x$` `` | texto (el código en línea no es matemática) |
| `$x + y` (sin cerrar) | texto (seguro con streaming) |

### F5b — `latex_compile`: LaTeX → PDF (backend)

`rag.agent.tools.LatexCompileTool` (`backend/rag/agent/tools/LatexTool.kt`) es
de la categoría `FILES`: pide permiso como `create_file`.

```text
document + name? + engine?
    -> valida (documento vacío, tope de 1 MB, nombre saneado)
    -> busca el motor en el PATH: pdflatex, xelatex
         (sin motor -> ERROR con guía de instalación: fail-fast)
    -> escribe <nombre>.tex en outputs/<chat-id>/
         (si el fragmento no trae \documentclass, se le pone preámbulo)
    -> compila en un directorio temporal (los .aux y .log no ensucian outputs)
    -> copia el PDF a outputs/<chat-id>/<nombre>.pdf
    -> ToolResult.Ok(artifacts = [PDF, TEX])  -> AttachmentCard
```

| Detalle | Decisión |
|---------|----------|
| Motor | `pdflatex` primero, `xelatex` después; el modelo puede pedir uno con `engine` |
| Sin TeX instalado | Error con guía (TeX Live / MiKTeX) — nunca un PDF vacío |
| Timeout | 60 s de compilación |
| Tope | 1 MB de documento, 60 caracteres de nombre |
| Salida | Dos adjuntos: el PDF y el `.tex` (el usuario puede corregir y recompilar) |

El motor se ejecuta con `-interaction=nonstopmode -halt-on-error
-file-line-error`, y su salida se lee en un hilo aparte para no llenar el
buffer del proceso. Si la compilación falla, del log se extraen las líneas de
error de LaTeX (las `!` y las `archivo:línea:`) con la línea del `.tex` donde
estaba el problema: ese error vuelve al modelo, que puede corregir y volver a
intentar.

---

## MCP: herramientas de servidores externos (F7 + F8)

La app puede hablar con servidores MCP (Model Context Protocol) para usar
herramientas que no están implementadas en la app. El transporte implementado
es **stdio** (F8): el servidor se lanza como proceso hijo y se le habla
JSON-RPC 2.0. El transporte http queda pendiente y la app lo dice con todas
las letras.

### El contrato (`rag.mcp`)

```kotlin
interface McpConnection {
    val serverId: String
    val displayName: String
    val protocolVersion: String get() = ""
    suspend fun listTools(): List<McpToolDescriptor>
    suspend fun callTool(name: String, args: JsonObject): McpToolResult
    suspend fun close()
}
```

`McpToolDescriptor` (nombre, descripción, JSON Schema), `McpToolResult`
(`Ok` con contenido / `Error`) y `McpContent` (`Text` o `Binary` en base64).

### La tool remota es una tool

`McpToolAdapter` implementa `Tool`, así que el resto de la app **no distingue
el origen**:

| Detalle | Decisión |
|---------|----------|
| Nombre | Calificado: `mcp__<servidor>__<herramienta>` (dos servidores pueden exponer tools homónimas) |
| Categoría | `MCP` → pide permiso (`/permitir-mcp`), apagado por defecto y por chat |
| Origen | `ToolOrigin.MCP` (para listarlas por separado; no cambia la ejecución) |
| Binarios | Se guardan en la carpeta del chat y aparecen como adjuntos |
| Errores | Del transporte o del servidor vuelven como `ToolResult.Error`: el modelo los ve y puede reintentar |

### El seam del transporte

`McpManager` pide conexiones al `McpConnector` y arma los adaptadores:

```
McpManager.refresh()
    -> por cada servidor declarado (y habilitado):
         connector.connect(server)   <-- EL seam (stdio: DefaultMcpConnector)
         connection.listTools()     -> adaptadores
    -> estado por servidor (conectado / no conectado / por qué)
```

`DefaultMcpConnector` elige el transporte según la declaración. Un servidor
caído no impide que los demás funcionen.

### El cliente por stdio (`McpStdioClient.kt`)

| Pieza | Qué hace |
|-------|----------|
| `McpProtocol` | JSON-RPC 2.0 **puro**: construir y leer mensajes (testeable sin IO) |
| `McpProcess` / `JvmMcpProcess` | El proceso hijo: entrada, salida y stderr |
| `StdioMcpConnection` | Lector en segundo plano, peticiones por id, timeout por request |
| `McpStdioConnector` | Lanza el proceso, hace el handshake y devuelve la conexión |

El ciclo es el del protocolo: `initialize` → `notifications/initialized` →
`tools/list` → `tools/call`. Los mensajes van **en una línea** (JSON
compacto delimitado por `\n`); lo que no sea un mensaje válido se ignora (algunos
servidores escriben logs en stdout) y las peticiones del servidor al cliente se
responden con `-32601`.

Detalles que importan:

- **stderr se drena en segundo plano**: si el servidor loguea mucho y nadie lo
  lee, el proceso se bloquea al escribir.
- **Timeout por petición** (`mcp.timeoutMs`, 30 s): al agotarse se avisa al
  servidor con `notifications/cancelled` y la herramienta devuelve un error
  controlado. La cancelación externa se propaga como cancelación.
- **En Windows** los `.cmd`/`.bat` se lanzan con `cmd.exe /c` (CreateProcess
  sólo corre binarios) y la línea va entre comillas dobles extra para que las
  rutas con espacios no se rompan.
- **Por qué no el SDK oficial**: `io.modelcontextprotocol:kotlin-sdk-client`
  exige Kotlin ≥2.2 y ktor ≥3.2.3 (la última, Kotlin 2.4 + ktor 3.5) y el
  proyecto está en Kotlin 2.1.0 + ktor 3.0.3. Adoptarlo sería subir el
  toolchain de todo el proyecto. Si algún día se actualiza, el SDK entra por
  `McpConnector` y el resto de la app no se toca.

### Dónde se ve

- **Pantalla MCP** (barra lateral, arriba de Ajustes) — declarar, editar,
  habilitar y quitar servidores, lanzar la conexión y ver el estado de cada uno
  y las herramientas descubiertas. Al abrirla reconecta; el botón permite
  reintentar. Los refrescos corren en `Dispatchers.IO` y se serializan con un
  mutex, y el estado (`mcpEstados`, `mcpConectando`) es reactivo.
- `/mcp` — estado de los servidores y cuántas tools MCP hay registradas.
- La sección `mcp` de `app-config.json`.

---

## Voz: dictado y chat por voz (V1)

La voz son **dos funciones sobre la misma maquinaria**:

| Función | Qué hace | Dónde se dispara |
|---------|----------|------------------|
| **Dictado** | Se pulsa el micrófono, se habla y el texto transcrito **aparece en el redactor** | Botón de micrófono en `ComposerBar` (o `/dictar`) |
| **Chat por voz** | Bucle `escuchar → enviar → responder → hablar` | `/voz` (el **Modo voz** dedicado es la vía principal) |

La regla de oro: **el texto transcrito entra por `ChatViewModel.send()`**. El chat por voz
**no es un segundo chat**: es el chat de siempre con otra entrada y otra salida. Por eso
RAG, herramientas, permisos, citas y persistencia funcionan exactamente igual, sin duplicar
nada.

### Los cuatro bordes

| Pieza | Responsabilidad |
|-------|-----------------|
| `voice.audio.Microphone` / `Playback` | Capturar y reproducir con `javax.sound.sampled` (JDK, sin dependencias nuevas) |
| `voice.audio.SilenceDetector` | Saber cuándo terminó de hablar el usuario (energía RMS, puro y testeable) |
| `voice.stt.*` / `voice.tts.*` | Transcribir y sintetizar (motor remoto o local) |
| `voice.session.VoiceSession` | El ciclo escuchar → transcribir → hablar |

`VoiceSession` **no sabe qué es un chat**: es audio puro y se testea con dobles. El bucle
con el chat vive en el frontend (`app.chat.ChatVoice`), que sí sabe de chats.

### El seam con el chat

Todo el enganche es **un solo punto** en el ViewModel:

```kotlin
/** Respuesta que el chat por voz está esperando (la completa el ViewModel). */
internal var voiceAnswer: VoiceAwait?
```

`sendInternal()` la completa cuando termina la respuesta y `handleCommand()` la completa
para las respuestas de los comandos (`/voz-off`, `/help`…). La capa de voz **no toca** el
bucle del agente, el RAG ni la persistencia: sólo usa `send()` y espera.

```
usuario habla
   -> JdkMicrophoneCapture.open()          [Dispatchers.IO]
   -> SilenceDetector.push()  -> "silencio" => fin de la frase
   -> AudioResampler.convert(-> 16 kHz mono PCM 16)
   -> SpeechToTextGateway.transcribe()
   -> vm.send(texto)          <-- MISMO camino que el chat de texto
   -> esperar vm.voiceAnswer
   -> TextToSpeechGateway.speak(respuesta)
```

### Detalles que importan

- **El micrófono se cierra mientras se reproduce la respuesta**: el ciclo es secuencial,
  no paralelo, así que el micrófono no escucha su propia voz (alucinación).
- **El dictado no se envía solo**: el texto transcrito queda en `composerInput` y el
  usuario lo revisa y lo manda. Para eso el texto del redactor se movió del composable al
  ViewModel (`ChatViewModel.composerInput`).
- **Sin permisos de tool para la voz**: el permiso del proyecto es para acciones que pide
  el **modelo**; el micrófono lo enciende el **usuario**, con un botón explícito.
- **Audio PCM 16 bits mono little-endian** en todos los contratos; el remuestreo a 16 kHz
  es una función ** pura** (`AudioResampler`), sin I/O y testeable.
- **Ningún dato de audio sale de la máquina** si el motor de dictado es local
  (`WHISPER_CLI`).
- **Sin motor configurado, la UI lo dice**: `VoiceConfig.validate()` y `VoiceService`
  lanzan `VoiceException` con el motivo (fail-fast) en vez de devolver un resultado vacío.
- **Ciclo secuencial y cancelación**: `cancel()` libera la espera de voz, así que el botón
  "Detener" también corta el chat por voz.

### Motores

| Función | Motor | Notas |
|---------|-------|-------|
| Dictado | `OPENAI` | `POST /v1/audio/transcriptions` (multipart armado a mano) |
| Dictado | `WHISPER_CLI` | Local: `whisper-cli` de whisper.cpp con su modelo GGML |
| Locución | `OPENAI` | `POST /v1/audio/speech` (se pide `wav`) |
| Locución | `SYSTEM` | `powershell` (`System.Speech`), `say` o `espeak-ng` |

Si la URL o la clave de voz quedan vacías, `AppConfig.resolvedVoice()` **hereda** las del
motor de inferencia activo: el mismo modelo que contesta el chat suele hablar.

### La voz del chat por voz NO es la del modelo

El modelo de LLM **no tiene voz**: la voz la elige el **motor de locución**.

| Motor | De dónde sale la voz | ¿Se puede fijar? |
|---|---|---|
| `OPENAI` | `voice.tts.voice` (por defecto `alloy`) y `voice.tts.speed` | Sí, desde Ajustes → Voz |
| `SYSTEM` | La del sistema operativo (Windows: la de `System.Speech`) | No: hoy el motor del sistema la elige y no la respeta |

El modelo de LLM sólo aporta URL y clave (por herencia). Y el modelo de **whisper** no
habla: sólo transcribe.

### Modelos de voz: catálogo, descarga y binario (V2)

El dictado local necesita **dos** cosas: el **modelo** (los `.bin` de whisper.cpp) y el
**binario** (`whisper-cli`). Las dos se gestionan como los modelos de LLM, pero **en un
catálogo aparte**.

| Pieza | Dónde | Qué hace |
|-------|-------|----------|
| `voice.catalog.VoiceModelPreset` | `voice-api` | Un modelo de voz del catálogo (repo + archivo + tamaño) |
| `voice.catalog.defaultVoiceModels()` | `voice-api` | Catálogo por defecto: los 6 modelos oficiales de whisper.cpp |
| `voice.catalog.isWhisperModelFile()` | `voice-api` | Qué archivos del repo son modelos (`ggml-*.bin`; ni los `.gguf` de otros proyectos ni los baselines de los tests) |
| `rag.voice.VoiceModelManager` | `backend` | Catálogo, descarga con progreso y cancelación, y **activación** |
| `voice.local.WhisperManager` | `voice-api` | Binario `whisper-cli`: propio, oficial (lo descarga `GestorBinario`) o del PATH |

**Por qué el gestor vive en el backend**: es el único módulo que ve `llm-api` (el
downloader con streaming y reanudación) **y** `voice-api` (los tipos). Así `voice-api`
sigue sin ktor y sin depender de `llm-api`.

#### La separación que evita confusiones

Los dos catálogos son **independientes**, y esa es la regla de oro:

| | Catálogo de texto | Catálogo de voz |
|---|---|---|
| Dónde vive | `llm.modelCatalog` | `voice.models` |
| Qué activa | `llm.hfRepo` / `llm.hfFile` (el motor de inferencia) | `voice.stt.whisperModelPath` (el dictado) |
| Archivos | `.gguf` | `.bin` (`ggml-*.bin`) |
| Carpeta | `<app-home>/models` | `<app-home>/models/voz` |
| En la UI | Modelos → **Modelos de texto (LLM)** | Modelos → **Modelos de voz (Whisper)** |

Si se mezclaran, "usar" un modelo de voz dejaría al motor local sin modelo. Por eso
`ModelManager.activate()` (el del LLM) nunca toca la sección `voice`, y
`VoiceModelManager.activate()` nunca toca `llm`.

En la UI (pantalla Modelos) el segmentado **Texto / Voz** cambia el buscador, el filtro
de archivos, el catálogo y el alta manual. Además:

- los repos de voz se marcan con la etiqueta **"Voz"** en los resultados;
- el botón del catálogo de voz dice **"Usar para el dictado"** (nunca "Usar");
- al configurar una API, un nombre de modelo de transcripción (`whisper-1`, `tts-…`)
  se rechaza con un mensaje que manda a Ajustes → Voz.

#### El binario whisper.cpp

`WhisperManager` usa el mismo `GestorBinario` que `llama-server` (módulo `binarios`):
ya no se clona ni se compila nada.

| Orden | Dónde busca |
|-------|-------------|
| 1 | `voice.stt.whisperCliPath` (un binario propio: la app no lo actualiza) |
| 2 | el oficial: `<app-home>/bin/whisper/<tag>-<variante>/…/whisper-cli[.exe]` |
| 3 | el PATH: `whisper-cli`, `whisper`, `whisper-cpp` |

Si no está, se **descarga** desde Ajustes → Voz ("Descargar whisper.cpp"). Si el oficial
falla al transcribir, el gestor decide (versión anterior, otra variante o una más vieja) y
la transcripción se reintenta en el acto (`WhisperCliSpeechToText`).

### Voces neuronales locales con sherpa-onnx (P5)

La locución local dejó de depender de `espeak-ng` (el motor del sistema en Linux): ahora hay
**voces neuronales** que corren en el equipo, sin internet.

| Pieza | Dónde | Qué hace |
|-------|-------|----------|
| `voice.sherpa.CatalogoVoces` | `voice-api` | Catálogo fijo: Kokoro multilingüe (54 voces, tres en español) y 7 voces Piper en español, con hablantes (`--sid`), calidad y tamaño. Puro: sin red ni disco. |
| `voice.sherpa.GestorVoces` | `voice-api` | Descarga reanudable y verificada (SHA-256 de la release `tts-models`) y extrae a `<app-home>/models/voces/<id>/`; la extracción va a una carpeta temporal y se mueve al terminar (una extracción a medias nunca queda como "descargada"). |
| `voice.tts.SherpaTextToSpeech` | `voice-api` | Un proceso `sherpa-onnx-offline-tts` por síntesis. Kokoro usa `--kokoro-*` y `--sid`; Piper/VITS usa `--vits-*` y `--vits-length-scale`. Reintenta con la versión de respaldo si el binario oficial falla. |
| `voice.local.SherpaManager` | `voice-api` | Binario propio (`voice.tts.sherpaPath`) u oficial (`binarios.DescriptorSherpa`, releases **1.x**). Las 2.x quitaron espeak-ng y no traen voces en español: no se usan. |
| `voice.tts.TextoParaVoz` | `voice-api` | Limpia el markdown (bloques de código → "(código)") y parte en frases. |
| `voice.session.LectorEnVoz` | `voice-api` | Lee por frases: sintetiza la siguiente mientras suena la actual (la primera empieza enseguida). |

Por qué **proceso y no JNI**: comparte la instalación y la política de versiones de P1, y un
crash nativo no tumba la app. El costo es que cada llamada carga el modelo; si la latencia
molesta, un JNI detrás de la misma interfaz `TextToSpeechGateway` es la fase siguiente.

En la UI: **Modelos → Voces para leer** (descargar, **Probar** con una frase, Usar, Quitar y
el estado del binario) y **Ajustes → Voz → Locución → Local (voces neuronales)** (voz,
hablante dentro de Kokoro, velocidad e hilos). Cada respuesta del asistente muestra el botón
**"Leer en voz alta"**; el chat por voz usa el mismo `LectorEnVoz` cuando `speakAnswers` está
encendido.

### Modo voz dedicado con gatito (P7)

`Screen.VOICE` es una pantalla propia: al entrar se **prepara** la sesión
(`startVoiceMode`, sin abrir el micrófono) y la conversación arranca recién con el botón
**Comenzar** (`comenzarConversacion`); al salir se liberan micrófono y altavoz
(`stopVoiceMode`). El chat no se muestra; la conversación se guarda igual en el chat activo.

| Pieza | Dónde | Qué hace |
|-------|-------|----------|
| `startVoiceMode` / `comenzarConversacion` / `stopVoiceMode` / `interrumpirVoz` | `app.chat.ChatVoice` | Preparar deja LISTO; Comenzar lanza el bucle `escuchar → pensar → hablar` sobre `send()`; endpointing de 1,1 s sólo en este modo (`ajustesModoVoz`), TTS obligatorio (fail-fast), lectura por frases y corte sin salir. Interrumpir vale en PENSANDO (corta la muletilla y da por vacía la respuesta) y en HABLANDO. |
| `VozFase` / `GatitoAnimo` | `app.core.UiState` | Estados de sesión (no persistidos): INACTIVA, LISTO, ESCUCHANDO, PENSANDO, HABLANDO, ERROR; seis ánimos. |
| `GatitoAvatar` | `app.screens` | Canvas puro (sin assets): pixel-art arcade en una grilla de 120 x 120, todo en el color acento del usuario. La silueta son píxeles sólidos aplanados en tramos por fila y ojos, nariz y boca son huecos (`BlendMode.Clear`) que muestran el fondo. Parpadea, mueve una cola pegada al cuerpo que asoma en ambas poses, tiene orejas romas fundidas en la cabeza y boca kawaii en ω en reposo; la boca crece con el nivel real del audio. Al hablar rebota con dos destellos y la cola al ritmo; al pensar se balancea y las burbujas ondulan. Sin marco alrededor: gato, cola y sombra centrados en el lienzo. Geometría y ánimos con tests (`GatitoPixelTest`). |
| `VozAnimo.kt` | `app.chat` | `animoDe()` por reglas (error, pregunta, disculpa, entusiasmo, pensar) e `animoConHisteresis()` de 2,5 s. Determinista y testeado. |
| `AudioLevelSource` | `voice-api` | Contrato opcional: `JdkMicrophoneCapture` y `JdkAudioPlayback` exponen el RMS del último bloque; `VoiceSession.nivel()` y `LectorEnVoz.nivel()` lo publican (o -1 si no hay dato). El ViewModel lo sondea a ~30 Hz. |

Latencia percibida: la muletilla "Mmm, dejame ver." se sintetiza una vez al entrar y se
reproduce si el LLM no empezó a responder en 1,2 s; la pantalla muestra el tiempo hasta el
**primer audio del turno**. Con la voz Kokoro se avisa (~5 s) y se ofrece cambiar a Piper
(~3 s); el aviso se cierra con la × o desaparece al medirse el primer audio. El modo es
**semidúplex** a propósito: el micrófono se cierra mientras suena la respuesta. El barge-in por
voz (micrófono abierto con cancelación de eco) queda como fase opcional fuera de P7.

En la UI: destino **Modo voz** en la barra lateral, subtítulos de una línea (toggle, sin
persistir), **Comenzar**, **Interrumpir** (botón o Esc) y **Salir**. La fase LISTO explica que
el micrófono se abre al pulsar Comenzar.

Captura: el clip se lleva a 16 kHz mono con un filtro box antes de decimar (anti-aliasing) y se
**normaliza a ~-3 dBFS** antes de transcribir. El detector de silencio estima el piso de ruido
con los primeros ~300 ms (umbral efectivo = `max(configurado, piso * 3)`, techo 0,06) y
whisper-cli corre con los núcleos disponibles (tope 8). `JdkAudioPlayback.stop()` cierra la
línea además de pararla, para desbloquear `write`/`drain`; `LectorEnVoz` sintetiza en un scope
propio, así cancelar no espera al motor nativo.

### Dónde se ve

- **Micrófono** en el redactor (`ComposerBar`) y barra de estado de voz (`VoiceBar`).
- **Modo voz** (`VoiceModePane`): pantalla dedicada con el gatito, subtítulos, Interrumpir y
  Salir.
- Comandos `/voz`, `/dictar` y `/voz-off`.
- **Ajustes → Voz** (`VoiceSettings`): motores, URL, clave, modelo, voz, velocidad,
  formato de captura, umbral de silencio, topes, y el estado del binario y del modelo
  del dictado local.
- **Modelos → Modelos de voz (Whisper)**: buscar, listar, descargar y activar los
  modelos de voz.
- **Modelos → Voces para leer**: descargar y probar voces de sherpa-onnx y elegir la de la
  locución.
- El botón **"Leer en voz alta"** de cada respuesta del asistente.
- La sección `voice` de `app-config.json`.

---

## Flujo de Datos Principal

```
Usuario escribe -> ChatViewModel.send()
    |- Si engine listo -> AgentLoop (stream) -> UI actualiza token a token
    |- Si engine NO listo -> encola en pendingMessages + muestra "..." en UI
                          |
              boot() en background (corrutina) — por fases con % en UiProgress
    |- Fase 1: KnowledgeBase.sync() -> indexa docs (globales + del motor activo)
    |- Fase 2: descarga modelo (%, MB/MB)
    |- Fase 3: llama-server oficial (sólo LOCAL): aplica la pendiente o, si no hay ninguno,
    |          descarga la variante del equipo (%); si arranca mal, el gestor revierte y reintenta
    |- Fase 4: LlmService.start() -> LocalServerManager.start() -> llama-server en puerto libre
    |- RagEngine creado -> ready = true -> processPendingMessages()
    |- En segundo plano: buscar versiones nuevas de llama.cpp/whisper.cpp (próximo arranque)
```

---

## Estado y organización del frontend

`ChatViewModel` es el dueño del estado: expone `MutableState` que Compose observa. Para que el
archivo no crezca, **las operaciones se reparten en archivos siblings como funciones de extensión
sobre el ViewModel** (Kotlin no tiene `partial class`):

| Archivo | Área | Contenido |
|---------|------|-----------|
| `ChatViewModel.kt` | núcleo | Estado, tema y perfiles de color, flujo del chat (envío, cola, cancelación, regeneración, edición) |
| `ChatLibrary.kt` | biblioteca | Árbol de chats y carpetas (crear, renombrar, mover, borrar) y persistencia en `config/chats.json`; selección y apertura de resultados del buscador |
| `ChatTitle.kt` | títulos | Heurístico por palabra sin Markdown, saneado del título del LLM, prompt acotado y disparo tras la primera respuesta (timeout 20 s, 2 intentos) |
| `ChatEngine.kt` | motor | Arranque en segundo plano, reinicio del gateway, documentación por motor |
| `ChatCatalog.kt` | catálogo | Modelos GGUF (descarga, búsqueda en Hugging Face, activación) y APIs remotas (alta, prueba de conexión) |
| `ChatCommands.kt` | comandos | Comandos de barra (`/help`, `/model`, `/thinking`, `/power`, `/tools`, `/permitir-*`, `/revocar-*`, `/permisos`), registro de uso y ayuda generada del catálogo |
| `ChatCommandCatalog.kt` | comandos | Catálogo único `CHAT_COMMANDS` (nombre, argumentos, ayuda) y `comandosSugeridos()`: filtro por prefijo, orden por uso y tope de 5 para el redactor |
| `ChatMessages.kt` | mapeo | Conversión entre `UiMessage` y `StoredMessage` (incluidas las tarjetas de herramientas y los adjuntos) |
| `ChatPermissions.kt` | permisos | Estado de permisos por chat y handshake `askPermission` / `answerPermission` con el backend |
| `PermissionDialog.kt` | permisos | Diálogo "¿Permitir?" (Permitir siempre / Una vez / Cancelar) |
| `AttachmentCard.kt` | adjuntos | Tarjeta de archivo producido por el modelo (Abrir / Guardar…) |
| `ChatVoice.kt` | voz | Dictado, chat por voz y mutadores de la config de voz |

Los miembros que hacen falta desde varias áreas son `internal` (visibles dentro del módulo del
frontend, no fuera). Las pantallas que usan una extensión la importan explícitamente.

### Estado observable (extracto)

```kotlin
var screen by mutableStateOf(Screen.CHAT)          // Pantalla actual
var messages by mutableStateOf(listOf<UiMessage>()) // Historial del chat
var ready by mutableStateOf(false)                 // Modelo listo?
var busy by mutableStateOf(false)                  // Generando respuesta?
var queued by mutableStateOf(false)                // Hay mensajes en cola
var progress by mutableStateOf<UiProgress?>(null)  // Progreso de descarga/arranque
var status by mutableStateOf("")                   // Texto de estado
var error by mutableStateOf("")                    // Error visible (banner)
var composerInput by mutableStateOf("")            // Texto del redactor (el dictado también escribe aquí)
var commandUsage by mutableStateOf(mapOf<String, Int>()) // Usos por comando (orden de las sugerencias)
var voiceListening by mutableStateOf(false)        // Grabando para el dictado
var voiceSpeaking by mutableStateOf(false)         // Reproduciendo la respuesta
var voiceActive by mutableStateOf(false)           // Chat por voz en marcha
var voiceTranscript by mutableStateOf("")          // Última transcripción
var voiceStatus by mutableStateOf("")              // Estado de la voz
var voiceError by mutableStateOf("")               // Error de voz
```

Reactividad: Compose se suscribe automáticamente a estos `MutableState`; los cambios producen
recomposición granular.

---

## Hilos y Concurrencia

| Componente | Dispatcher / Thread | Responsabilidad |
|------------|---------------------|-----------------|
| `ChatViewModel.scope` | Dispatchers.Main (Swing) | Estado UI, corrutinas de vida larga |
| `KnowledgeBase.sync` | Dispatchers.IO | I/O disco + red (GitHub) |
| `HuggingFaceDownloader` | Dispatchers.IO | Streaming HTTP chunks -> archivo |
| `GestorBinario` | Dispatchers.IO | releases de GitHub, descarga + sha256, extracción |
| `LocalServerManager` | Dispatchers.IO | ProcessBuilder, health polling |
| `RagEngine.prepare` / `AgentLoop` | Dispatchers.IO | HTTP streaming al gateway + ejecución de herramientas |
| `ChatViewModel.testApi` | Dispatchers.IO + withTimeout(20 s) | GET /models de prueba ("Probar conexión") |
| `JdkMicrophoneCapture` / `JdkAudioPlayback` | Dispatchers.IO | Captura y reproducción de audio (`javax.sound.sampled`) |
| `voice.net.Http` (STT/TTS remoto) | Dispatchers.IO | HTTP con el `HttpClient` del JDK |
| `WhisperCliSpeechToText` / `SystemTextToSpeech` | Dispatchers.IO | Proceso externo (whisper.cpp) o motor de voz del sistema |
| `JFileChooser` | EDT de Swing | Diálogo "Guardar como…" / "Agregar archivos…" |
| UI updates | Dispatchers.Main | MutableState -> recomposición Compose |

Regla: todo I/O bloqueante va a `Dispatchers.IO`. La UI nunca se bloquea — `boot()` lanza en
segundo plano y el chat es usable de inmediato.

---

## Configuración Persistida

Archivo: `<app-home>/config/app-config.json`

```json
{
  "llm": {
    "configVersion": 12,
    "mode": "LOCAL",
    "hfRepo": "unsloth/Phi-4-mini-instruct-GGUF",
    "hfFile": "Phi-4-mini-instruct-Q4_K_M.gguf",
    "llamaVariante": "auto",
    "autoActualizarBinarios": true,
    "modelCatalog": [],
    "apiPresets": [],
    "uiDark": false,
    "uiAccent": -10401042
  },
  "rag": {
    "githubSources": [],
    "internalDocsDirs": ["internal-docs"],
    "chunkSize": 1200,
    "topK": 5
  },
  "tools": { "enabled": true, "timeoutMs": 60000 },
  "outputs": { "dir": "outputs", "maxFileMb": 5, "maxDownloadMb": 50 },
  "latex": { "engine": "", "timeoutMs": 60000, "maxDocumentKb": 1024 },
  "mcp": { "servers": [] },
  "voice": {
    "enabled": false,
    "stt": { "provider": "NONE", "baseUrl": "", "model": "whisper-1", "language": "es" },
    "tts": {
      "provider": "NONE",              // NONE | OPENAI | SYSTEM | SHERPA
      "baseUrl": "", "model": "tts-1", "voice": "alloy", "speed": 1.0,
      "sherpaVoz": "kokoro-int8-multi-lang-v1_0", "sherpaHablante": -1,
      "sherpaHilos": 0, "sherpaPath": "", "sherpaVelocidad": 1.0
    },
    "capture": { "sampleRate": 16000, "silenceThreshold": 0.02, "silenceTimeoutMs": 1500 },
    "speakAnswers": true,
    "models": [],                      // catálogo de modelos de voz (los .bin de whisper.cpp)
    "modelsDir": "models/voz",         // dónde se guardan los descargados
    "vocesDir": "models/voces"         // dónde se guardan las voces de sherpa-onnx
  }
}
```

- Carga: `AppConfig.loadOrCreate()` (crea defaults + system prompt + carpeta docs si es la
  primera vez).
- Persistencia: `config.save()` atómica (JSON pretty-print).
- **Migración por `configVersion`**: la versión actual es **12**. v1→v2: se eliminan las APIs
  localhost prefijadas. v2→v3: `chatTimeoutMs = 0` (sin límite de
  tiempo por respuesta). v3→v4: se agregan las secciones `tools`, `outputs`, `latex` y `mcp`,
  **con los mismos valores que usaban las constantes del código**: una instalación migrada se
  comporta exactamente igual que antes. v4→v5: se agrega la sección `voice`, **apagada**
  (`enabled: false`, motores `NONE`): la voz entra sin cambiar el comportamiento de nadie.
  v5→v6: los modelos de texto pasan a `models/texto`. v6→v7: llama.cpp y whisper.cpp dejan de
  clonarse y compilarse (binarios oficiales); se olvidan las rutas a binarios de los clones
  viejos y la ruta del modelo de voz pasa a ser relativa al `app-home`. v7→v8: las claves
  (`llm.apiKey`, `apiPresets[].apiKey`, `voice.stt/tts.apiKey`) pasan a `config/credentials.json`
  agrupadas por proveedor; el archivo se escribe **antes** de borrarlas de la config, y si no se
  puede escribir no se migra (se reintenta en el próximo arranque).
- **Claves de API**: nunca en `app-config.json`. `CredentialStore.effective(id)` = lo guardado
  (resolviendo `{env:}`/`{file:}`) → la variable estándar del proveedor → "". Chat, voz y prueba de
  conexión piden la clave por URL (`keyFor`), así una clave sirve para todas las APIs del proveedor.
  La UI sólo recibe `masked()` (una referencia se muestra tal cual: no es secreta).
- v8→v9 (P4): se agregan al `modelCatalog` guardado los presets con visión (Qwen3-VL) cuyo id
  no exista. Campos nuevos: `hfMmproj` (proyector del modelo activo) y `visionApiId`.
- v9→v10: si no hay fuentes de GitHub quedan las de FunshiEngine (OpenGL, CLI y Assets, con
  sus traducciones) y, si los fragmentos eran los de fábrica (1200/150), pasan a 1600/200:
  las plantillas de código ya no se cortan.
- v10→v11: `ui.commandUsage` (conteo de comandos para ordenar las sugerencias del redactor)
  entra vacío; nada más cambia.
- v11→v12: `voice.tts.avisoKokoroOculto` entra en `false` (el aviso de voz lenta se sigue
  mostrando hasta que el usuario elija "No volver a mostrar"; Ajustes → Voz lo reactiva).
- **Visión (P4)**: `ChatMessage.images` (data URLs) hace que el gateway mande `content` como
  array `[image_url…, text]`. En el frontend (`ChatImages.kt`) las imágenes se guardan en
  `chats/<chat>/img/<hash>.jpg` y viajan como rutas hasta `sendInternal`, que elige quién las ve
  (`destinoVision`: el motor si tiene visión, si no `visionApiId`) y las convierte con el tope
  del proveedor. El `mmproj` vive en `models/texto/mmproj/<owner>__<repo>/`.
- **¿Quién ve imágenes?** `motorVe()` decide: local = `hfMmproj` no vacío; remoto =
  `modeloRemotoVe(nombre)`, una heurística por familias conocidas (`gpt-4o`, `gpt-4.1`, `gpt-5`,
  `gemini`, `claude-3/4`, `qwen*-vl`, `llava`, `pixtral`, `gemma-3`, `o1…o4`…). Un nombre
  desconocido se trata **sin visión**: es preferible avisar antes de enviar que fallar en el
  proveedor. Con visión bloqueada, el clip muestra `ImageNotSupported`, el redactor dice
  "Imágenes desactivadas" y adjuntar/pegar/soltar/enviar explican el motivo (`motivoSinVision`).
- **Cambio de modelo en caliente**: `ModelSelector` lista sólo modelos locales **descargados** y
  APIs guardadas; `activateModel`/`activateApi` reinician el motor (`stop` + `boot`). Activar un
  modelo local llama además a `models.useLocal()`: elegirlo estando en REMOTE cambia el modo.
- Las secciones `tools`, `outputs` y `latex` **no son decorativas**: los lee el código (topes de
  tamaño, motor de LaTeX, timeout por herramienta) y se editan en **Ajustes → Herramientas**.
- La sección `mcp` declara los servidores MCP (id, nombre, transporte, comando/args/env o URL,
  habilitado) y el timeout de las peticiones (`mcp.timeoutMs`). Con transporte **stdio** el
  servidor se lanza como proceso y se le habla MCP; con `http` el estado lo dice: todavía no está
  implementado. Se administra en la **pantalla MCP** (barra lateral) y el estado también se ve
  con `/mcp`.
- La sección `voice` declara los motores de dictado y locución, el formato de captura y los
  topes de tiempo (`voice.capture.*`, `voice.maxSpeakChars`). Si la URL o la clave de voz
  quedan vacías, `AppConfig.resolvedVoice()` **hereda** las del motor de inferencia activo.
  Además declara el **catálogo de modelos de voz** (`voice.models`) y su carpeta
  (`voice.modelsDir`). Con `provider: SHERPA` la locución es local: `voice.tts.sherpaVoz`
  (id del catálogo), `sherpaHablante` (`--sid`, -1 = el de español), `sherpaHilos` (0 =
  automático), `sherpaPath` (binario propio) y `sherpaVelocidad`; las voces van a
  `voice.vocesDir`. Se edita en **Ajustes → Voz**.

El árbol de chats vive aparte, en `<app-home>/config/chats.json` (esquema recursivo
`StoredNode`: carpetas con hijos y chats con mensajes; las tarjetas de herramientas se guardan en
`StoredMessage.toolCards`, los adjuntos en `StoredMessage.attachments`, los permisos concedidos
en `StoredNode.grantedCats` y el estado del nombre automático en `StoredNode.autoName`). Los
chats guardados antes de estas features se siguen leyendo: los campos ausentes toman su valor por
defecto (sin tarjetas, sin adjuntos, sin permisos; `autoName` se infiere del nombre).

### Títulos automáticos

`ChatTitle.kt` separa dos caminos. El **heurístico** corre siempre al persistir: toma el primer
mensaje del usuario, quita encabezados/viñetas/citas/backticks, se queda con la primera frase y
recorta a ≤ 48 caracteres y ≤ 8 palabras en un espacio (elipsis sólo si se truncó). El **LLM**
corre una vez por chat, después de la primera respuesta exitosa y sólo si `autoName` sigue
activo: pide 3-6 palabras con un prompt acotado a ~1200 caracteres, con `withTimeoutOrNull(20 s)`
y máximo 2 intentos por sesión. Al volver revalida que el nodo exista, conserve `autoName` y no
haya cambiado de nombre; aplicar un título fija `autoName = false`. Los errores son silenciosos
porque el heurístico ya dejó un nombre legible. "Regenerar título" reutiliza el mismo camino sin
las condiciones de "primera respuesta".

### Búsqueda de chats

`ChatTree.searchHits()` recorre el árbol con el camino de carpetas y devuelve `ChatSearchHit`.
La consulta se pliega (minúsculas + sin tildes) con un mapa carácter plegado → índice original,
de modo que el resaltado cae bien con acentos. Todos los términos deben aparecer (AND) en
nombre + carpetas ancestras + mensajes, como prefijo de palabra. El ranking es: nombre exacto
1000, prefijo 600, nombre contiene 400, carpeta 200, contenido `50 + 10·hits` (tope 5); el
desempate usa el largo y el nombre plegado. El snippet toma ±40 caracteres del primer match
(prefiere un mensaje del usuario) o `En <carpeta>` si sólo coincidió la carpeta. El índice por
chat se cachea y se invalida por nombre, camino de carpetas o identidad de la lista de mensajes,
así tipear no renormaliza todo el historial en cada tecla.

---

## Manejo de Errores

```kotlin
sealed class LlmErrorCode {
    object NO_CONFIGURADO : LlmErrorCode()      // Config invalida, binario faltante
    object DESCARGA_FALLIDA : LlmErrorCode()    // Red, integridad, 404
    object SERVIDOR_CAIDO : LlmErrorCode()      // Puerto ocupado, proceso muerto
    object TIMEOUT : LlmErrorCode()             // Health check, build, descarga
    object CANCELADO : LlmErrorCode()           // Usuario cancelo
}

data class LlmException(
    val code: LlmErrorCode,
    val message: String,
    val retryable: Boolean,
    val cause: Throwable? = null
)
```

- `retryable = true` -> botón "Reintentar" en la UI.
- `retryable = false` -> requiere acción del usuario (config, instalar git/cmake).
- Logs: `LocalServerManager` guarda el tail (últimos 40 KB) en `llama-server.log` y lo adjunta a
  las excepciones.
- Los errores del modelo en tool calling **no** son excepciones: son feedback (`Invalid.reason`)
  que vuelve al modelo para que reintente.

La voz replica el patrón con `voice.error.VoiceException` + `VoiceErrorCode`
(`CONFIG_INVALIDA`, `MICROFONO_NO_DISPONIBLE`, `TRANSCRIPCION_FALLIDA`, `LOCUCION_FALLIDA`,
`TIMEOUT`, `CANCELADO`): mismo código, mismo `retryable`, misma guía de instalación cuando
falta un motor externo (whisper.cpp, motor de voz del sistema).

---

## Pantallas y Componentes (Frontend)

| Archivo | Responsabilidad |
|---------|-----------------|
| `app/Main.kt` | Entry point, ventana (recuerda tamaño y posición), tema, atajos de teclado |
| `app/theme/Theme.kt` | Esquema de colores completo a partir del acento, tipografía y formas |
| `app/shell/AppShell.kt` | Layout raíz: barra lateral + pantalla activa + banners de error y progreso |
| `app/shell/Sidebar.kt` | Barra lateral única (264/60 dp): nuevo chat, buscador (Ctrl+K; `Enter` abre, `↑↓` mueven, `Esc` limpia), chats, navegación; el pie con el modelo ya no se muestra expandida (sólo el punto de estado al colapsar) |
| `app/shell/ChatTreeList.kt` | Árbol de chats/carpetas (drag & drop, click derecho o "…"); la fila activa se resalta sólo en la pantalla del chat. En la búsqueda: filas planas de dos líneas con ranking, snippet y coincidencia resaltada, selección visible y "Sin resultados". Durante el arrastre: fantasma con ícono, destino pintado (dentro/después/inválido), línea de inserción, ayuda al pie y auto-expansión de carpetas cerradas |
| `app/chat/ChatPane.kt` | UI del chat: cabecera (título con tooltip, modo General/Docs, menú ⋮ con "Regenerar título"), mensajes (columna de 860 dp centrada), redactor y línea de estado |
| `app/chat/ModelSelector.kt` | Selector de modelo de la franja inferior del redactor: etiqueta del motor activo y menú con modelos locales descargados + APIs guardadas (activo, insignia de visión); sin opciones lleva a Modelos |
| `app/chat/MessageBubble.kt` | Mensaje: burbuja del usuario, respuesta de la IA a todo el ancho, acciones al pasar el mouse |
| `app/chat/ToolCallCard.kt` | Tarjeta de herramienta: nombre, argumentos, estado y resultado |
| `app/chat/AttachmentCard.kt` | Tarjeta de adjunto: nombre, tamaño, tipo y acciones Abrir / Guardar… |
| `app/chat/PermissionDialog.kt` | Diálogo de permiso de herramienta (Permitir siempre / Una vez / Cancelar) |
| `app/chat/ComposerBar.kt` | Redactor, cola de mensajes, enviar/detener y sugerencias de comandos con teclado (↑↓, Tab, Esc); adjuntar, dictado y el selector de modelo viven en una franja inferior separada por una línea punteada |
| `app/chat/ChatVoice.kt` | Estado y operaciones de voz: dictado, chat por voz y mutadores de la config de voz |
| `app/chat/VoiceBar.kt` | Barra de estado de voz y botón de dictado |
| `app/chat/ChatScrollbarAdapter.kt` | Scrollbar de altura estable (no salta con respuestas largas) |
| `app/chat/LoadingPane.kt` | Pantalla de carga completa (fallback + reintentar) |
| `app/uml/UmlScreen.kt` | Pantalla **Diagramas UML** (debajo de Modo voz): Nuevo (plantillas), Abrir/Guardar/Guardar como, fila de pestañas y atajos (Ctrl+S, Ctrl+Shift+S, Ctrl+W, Ctrl+Tab; Ctrl+Z / Ctrl+Y en el editor), Descargar (`.mmd`, `.md`, `.svg`, `.png`), generar/corregir con IA, editor Mermaid y vista previa navegable (zoom con rueda, arrastre) con errores por línea; sin pestañas muestra un aviso con Nuevo y Abrir |
| `app/uml/UmlState.kt` | Estado de la pantalla: pestañas (abrir varios archivos o carpetas enteras, activar, cerrar con confirmación, se pueden cerrar todas, Ctrl+Tab), guardar directo / guardar como, importación/exportación con `JFileChooser` (muestra ocultos), llamadas a `engine.gateway` con timeout y saneado, avisos, autoguardado de la sesión, archivo de versiones, historial y contexto (archivos y carpetas) |
| `app/uml/UmlDocumento.kt` | `DocumentoUml`: una pestaña (texto, resultado, última escena válida, zoom, ruta, origen, cambios, deshacer/rehacer), `PilaDeshacer` (agrupa la escritura por palabra, tope de 200 pasos), `cursorTrasCambio` y `expandirParaAbrir` (carpetas a archivos para Abrir) y helpers puros de vecina al cerrar, Ctrl+Tab y formatos reescribibles |
| `app/uml/UmlSesion.kt` | Sesión de pestañas en `app-home/uml/sesion/` (`sesion.txt` + `<id>.mmd`), parseo tolerante, escritura atómica del índice y migración del `borrador.mmd` de P13 |
| `app/uml/UmlSeleccionCarpeta.kt` | Lógica pura del panel de una carpeta de contexto: filas por nivel (con carpetas de un solo hijo juntas), casilla de carpeta, uso contra el cupo, truncar con la regla automática y migas |
| `app/uml/UmlPanelCarpeta.kt` | Panel sobre la pantalla UML (doble clic en el chip de una carpeta, o solo si no entró entera): navegar, marcar, barra de presupuesto con la marca del modelo local, Truncar / Aplicar |
| `app/uml/UmlTrabajo.kt` | Historial de versiones: `historial/<fecha>-<slug>.mmd` (últimas 12), con helpers puros de nombre, slug, fecha y poda |
| `app/uml/UmlContexto.kt` | Contexto para la IA: allowlist de extensiones, recorrido de carpetas (exclusiones, `.gitignore` simple, profundidad 8), priorización por presupuesto, chips por carpeta, límites (40 archivos, 32 KB por archivo, 128 KB total), bloques cercados y recorte UTF-8 seguro |
| `app/uml/UmlPreview.kt` | Pintor Compose de la `Escena` (cajas, textos, aristas con puntas UML, marcos, notas, líneas de vida), colores del tema, navegación de la vista previa (zoom con rueda y arrastre con límites) y `renderPng` (2x, paleta clara) con `renderComposeScene` + Skia |
| `app/chat/ChatUml.kt` | "Abrir en UML": detecta mermaid/plantuml en un bloque, convierte PlantUML si hace falta y navega con el código cargado |
| `app/screens/AssetsScreen.kt` | **Assets**: placeholder estático ("en preparación"); no toca config ni persiste nada |
| `app/screens/McpScreen.kt` | **MCP** (arriba de Ajustes): resumen de conexión, conectar todos, timeout y una tarjeta por servidor con estado, interruptor, declaración editable, herramientas descubiertas y listado de argumentos (uno por línea) |
| `app/screens/ModelsScreen.kt` | Catálogo de modelos: descargar/activar, agregar repo de HF |
| `app/screens/ApisScreen.kt` | Motor: LOCAL/REMOTE, colección de APIs, prueba de conexión, docs por API |
| `app/screens/SettingsPane.kt` | Tema claro/oscuro, color de acento (y la sección de voz) |
| `app/screens/VoiceSettings.kt` | Ajustes → Voz: motores de dictado y locución, captura y topes |
| `app/screens/SettingsComponents.kt` | `themeOption`, `RadioGroup` reutilizables |
| `app/ui/Markdown.kt`, `app/ui/CodeBlock.kt` | Render de markdown y de bloques de código |
| `app/ui/Scrollbar.kt` | `ThemedVerticalScrollbar`: scrollbar con el color del tema y **control por teclado** (Tab + ↑ ↓ / Re Pág / Av Pág / Inicio / Fin) |

Los paneles largos (Motor, Config, Modelos) usan `verticalScroll` + `VerticalScrollbar`
(`rememberScrollbarAdapter`, no `LazyColumn`) para conservar el scroll del mouse.

### El scrollbar (color y teclado)

El scrollbar de Compose es **negro con 12% de opacidad**: sobre el tema oscuro
(es el de la app) es invisible, y el panel parece que no se desplaza. Por eso
todos los scrollbars pasan por `app.ui.ThemedVerticalScrollbar`, que:

- usa el color del tema (`onSurface` con 45% de opacidad, 85% al pasar el
  mouse) y se pinta como "hover" cuando tiene el foco;
- es **focusable**: con `Tab` se llega al thumb y con las flechas **↑ ↓** se
  mueve el contenido **sin mouse** (`Re Pág`/`Av Pág` saltan una pantalla,
  `Inicio`/`Fin` van a los extremos).

La lógica de teclas está en la función pura `app.ui.scrollTargetForKey`, que
se testea sin Compose (`ScrollbarKeysTest`).

### Diagramas UML (P10)

El camino es siempre el mismo: **texto → parseo → modelo → layout → `Escena` → salida**.

1. El editor (o un archivo, o un bloque del chat) entrega Mermaid. `parsear` valida la cabecera
   (`classDiagram`, `sequenceDiagram`, `stateDiagram-v2`, `graph`/`flowchart`), tolera líneas
   desconocidas como advertencias y devuelve `diagrama` nulo con `error` (línea + motivo) si no
   hay nada reconocible.
2. `construirEscena` ubica las cajas por capas (herencia arriba en clases; camino más largo en
   estados y flujo; columnas y filas en secuencia) y resuelve aristas. Las aristas que saltean
   capas bordean por un canal a la derecha en lugar de atravesar cajas.
3. La UI pinta la `Escena` con `EscenaCanvas` usando los colores del tema; si el texto no parsea,
   se conserva la última escena válida y se muestra el error. El zoom no reparsea: la rueda del
   mouse ajusta la escala (20 %–400 %) y, fuera del modo "Ajustada", se puede arrastrar para
   mover la vista. El desplazamiento sobrevive a los cambios de zoom, se reinicia al cambiar de
   escena o volver a "Ajustada" y se limita para que la escena no salga de la vista.
4. `SvgExporter` serializa la misma escena con paleta clara; PNG usa la misma escena a 2x dentro
   de `renderComposeScene` y Skia. Importación: `.mmd`/`.md` (primer bloque mermaid) y
   `.puml`/`.plantuml` (conversión a Mermaid antes de parsear).
5. IA: "Generar" arma un prompt con la instrucción y "Corregir" suma el diagrama actual; se
   extrae el primer bloque Mermaid de la respuesta y **sólo** se reemplaza el texto si parsea.
   "Contexto" adjunta archivos o carpetas de código y diagramas (recorrido, exclusiones,
   `.gitignore` y topes en `UmlContexto`) como bloques cercados con ruta relativa, para que el
   modelo respete nombres y convenciones existentes. La respuesta se aplica a la pestaña que
   hizo el pedido, aunque el usuario haya cambiado de pestaña mientras tanto.
   Timeout de 120 s y avisos claros si el motor no está listo.
6. Pestañas y persistencia (P16): cada archivo abierto es un `DocumentoUml` (texto, escena,
   zoom, ruta de guardado, origen y si tiene cambios). La sesión (orden, activa y texto de cada
   pestaña) se autoguarda en `app-home/uml/sesion/` con debounce de 700 ms y se restaura al
   abrir la pantalla; el `borrador.mmd` de P13 se migra una vez. Cuando la IA reemplaza un
   diagrama o se cierra una pestaña sin guardar, el texto anterior se archiva en
   `app-home/uml/historial/` (últimas 12) y **Historial** lo abre en una pestaña nueva.

Las etiquetas de las aristas se ubican sobre el tramo medio; si ese tramo es vertical se corren
a la derecha para que la flecha no las atraviese. `ZonaEtiquetas` desplaza en vertical las que
caen sobre la misma franja (varias transiciones entre las mismas filas), los canales de vuelta
se separan según el ancho de su etiqueta y el estado final `[*]` se fuerza a la última fila.
Las vueltas salen por abajo del origen y entran por arriba del destino, usando los huecos entre
filas, y eligen costado según dónde esté el destino (alternando si está centrado). La escena se
normaliza para que los canales de la izquierda no dejen coordenadas negativas. Las etiquetas
llevan un fondo del color de la caja (`Texto.fondo`, chip en `Linea.etiqueta`) y se pintan en
una segunda pasada, después de todas las aristas, en la vista previa y en el SVG.

Lo que queda para P6 (inspector, undo/redo, PDF, draw.io, escáner de código, chat lateral) no
cambia este pipeline: se agrega encima de la `Escena`.

---

## Extensibilidad

1. **Nueva herramienta**: implementa `Tool` en `rag.agent`, declara su `ToolCategory` (`NONE` si no
   tiene efecto externo) y regístrala en `ToolRegistry` (el ViewModel la instancia en
   `ChatViewModel.tools`). Si devuelve archivos, agregalos como `Artifact` en `ToolResult.Ok` para
   que aparezcan como adjuntos.
2. **Nueva fuente RAG**: implementa `DocSource` y agrégala a `KnowledgeBase.sync()`.
3. **Nuevo proveedor LLM**: implementa `LlmGateway` y regístralo en `LlmService.start()`.
4. **Nueva pantalla**: añade el valor al enum `Screen`, el `case` en `AppShell` y el destino en
   `NAVEGACION` (`app/shell/Sidebar.kt`).
5. **Config extra**: extiende `LlmConfig` / `RagConfig` (serialización automática con
   `@Serializable`).
6. **Nuevo motor de voz**: implementa `SpeechToTextGateway` o `TextToSpeechGateway` en
   `voice-api` y regístralo en `voice.service.VoiceService` (la app no cambia).

---

## Requisitos de Ejecución

- JDK 21 (Eclipse Temurin recomendado)
- Conexión a Internet la primera vez (la app baja `llama-server` de las releases oficiales);
  sin red, sirve un `llama-server` del PATH o el indicado en `llm.llamaServerPath`
- API compatible con OpenAI (opcional, para modo REMOTE)
- Windows/Linux/macOS — Compose Desktop genera instaladores nativos
- **TeX Live o MiKTeX (opcional, sólo para `latex_compile`)**: sin él, la
  matemática del chat funciona igual (JLaTeXMath) y la tool devuelve un error
  con la guía de instalación.
- **whisper.cpp (opcional, sólo para el dictado local)**: la app baja el `whisper-cli`
  oficial; el modelo GGML se descarga desde Modelos. Sin él, el dictado puede usar la API remota.
- **Un micrófono (opcional)**: sin micrófono, la voz lo dice con un error tipado
  (`MICROFONO_NO_DISPONIBLE`) y el resto de la app sigue igual.

---

## Directorio de Trabajo (app-home)

```
~/.docs-chatbot/  (o $DOCS_CHATBOT_HOME o -Dapp.home=...)
├── config/
│   ├── app-config.json      # configuración persistida (sin claves)
│   ├── perfil.md            # perfil del asistente (Silvy), {nombre} = perfil.nombre
│   ├── credentials.json     # claves de API por proveedor (permisos 600)
│   ├── chats.json           # guardado atómico; chats.json.bak = el guardado anterior           # árbol de chats (carpetas + mensajes + tool cards)
│   └── system_prompt.md     # prompt del sistema (editable)
├── models/                  # GGUF descargados
│   └── voz/                 # modelos de voz (los .bin de whisper.cpp)
├── bin/
│   ├── llama/               # llama-server oficial: <tag>-<variante>/ + installed.json
│   └── whisper/             # whisper-cli oficial: <tag>-<variante>/ + installed.json
├── api-docs/<id>/           # documentación por motor (API o "local")
├── uml/                     # trabajo de Diagramas UML
│   ├── borrador.mmd         # último texto (autoguardado)
│   ├── borrador.nombre      # nombre sugerido para las descargas
│   └── historial/           # versiones anteriores (<fecha>-<slug>.mmd, últimas 12)
├── logs/
│   └── llama-server.log
├── data/cache/              # repos GitHub clonados para indexación
└── internal-docs/           # docs locales del usuario (.md, .txt, .rst, .adoc)
```
