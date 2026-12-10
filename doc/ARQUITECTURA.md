# Arquitectura — FunshiEngineAI

Documento de diseño de la app: qué piezas la forman, cómo dependen unas de otras, cómo
fluye cada pedido y qué reglas mantienen limpia la estructura.

- Árbol de archivos y decisiones de diseño: [PROJECT_STRUCTURE.md](PROJECT_STRUCTURE.md)
- Diagramas UML (capas, componentes, secuencias, estados, despliegue): [uml/ArquitecturaUML.es.md](uml/ArquitecturaUML.es.md)
- Diagramas de clases: [uml/DiagramaClases.es.md](uml/DiagramaClases.es.md)
- Uso de la app: [MANUAL_DE_USO.md](MANUAL_DE_USO.md)

## 1. Propósito y contexto

FunshiEngineAI es un asistente de escritorio para el motor **FunshiEngine**. Escribe código
básico y sugiere documentación a partir de una base de conocimiento, y **no inventa**: si
no hay una referencia que respalde la respuesta, lo dice.

| Función | Qué hace |
|---|---|
| Chat | Conversación con un modelo LLM local (llama.cpp) o remoto (API compatible con OpenAI), con árbol de chats y carpetas |
| Modo Docs (RAG) | Responde sólo con la documentación indexada, cita las fuentes y verifica las citas |
| Herramientas | El modelo pide acciones a la app: hora, archivos, web, LaTeX y servidores MCP, con permiso por chat |
| Voz | Dictado, chat por voz y un **Modo voz** dedicado; motores remotos o locales |
| Diagramas UML | Editor Mermaid con vista previa, pestañas, IA que genera o corrige y contexto de código |
| Assets y Pixel Art | Estudio de pixel art con agente pintor por herramientas, difusión local Pixel Art XL (`stable-diffusion.cpp`), cuantización 8×, autotile 16 y puente directo con `FunshiAssets` / MCP |

Sistemas externos:
- Hugging Face, para buscar y descargar modelos GGUF y de voz.
- GitHub, para los binarios oficiales de `llama-server`, `whisper-cli`, `sherpa-onnx` y `stable-diffusion.cpp`, y para los repos de documentación.
- Los procesos `llama-server`, `whisper-cli`, `sherpa-onnx-offline-tts`, `sd` y `FunshiAssets --serve-jsonl`.
- Los servidores MCP, que la app lanza como procesos hijos.
- La API remota que elija el usuario.

## 2. Capas y regla de dependencias

```
 Interfaz        frontend/ (Compose Desktop: app.shell, app.chat, app.screens, app.uml)
                      │
 Aplicación      backend/  rag.engine · rag.agent · rag.mcp · rag.retrieval · rag.config
                      │                     │
 Servicios       llm-api/ (LlmService,      voice-api/ (VoiceService, VoiceSession,
                 LlmGateway, llama-server)  motores STT/TTS, audio)
                      │                     │
 Plataforma      binarios/ (releases, hardware, instalación y política de versiones)

 Bibliotecas     uml/ (modelo, Mermaid, layout, SVG)   estructuras/ (árboles, colas…)
```

Reglas:

1. **Las dependencias sólo apuntan hacia abajo.** El backend no conoce Compose. `llm-api`
   y `voice-api` no conocen el RAG. `uml` y `estructuras` no dependen de nadie.
2. **Sólo el frontend toca Compose y Swing.** La lógica que decide algo (parsear, ordenar,
   recortar, elegir) es una función pura con su test, aunque viva en el frontend.
3. **El modelo usa el mismo camino que el usuario.** El texto dictado entra por
   `ChatViewModel.send()`, igual que el escrito. Las herramientas MCP son `Tool` como las
   propias, y todas pasan por la misma puerta de permisos.
4. **Config validada antes de tocar red o procesos (fail-fast).** `LlmConfig.validate()`
   y `VoiceConfig.validate()` cortan con un error tipado y no con un resultado vacío.
5. **La salida del modelo es entrada no confiable.** Se sanitiza, se repara y se reintenta.
   El modelo nunca elige carpetas ni ejecuta nada sin pasar por `ToolPermissions`.

## 3. Módulos

| Módulo | Responsabilidad | API principal | Depende de |
|---|---|---|---|
| `binarios` | Bajar, instalar, validar y revertir binarios oficiales según el hardware | `GestorBinario`, `DetectorHardware`, `clasificarFallo()`, `Registro` | — |
| `llm-api` | Gateway OpenAI-compatible con streaming SSE; `llama-server` local; catálogo y descarga de modelos; claves por proveedor; imágenes | `LlmService`, `LlmGateway`, `OpenAiCompatibleGateway`, `LocalServerManager`, `ModelManager`, `CredentialStore`, `ImagePrep` | binarios |
| `voice-api` | Audio, dictado y locución; sesión de voz; voces y modelos locales | `VoiceService`, `VoiceSession`, `LectorEnVoz`, `SpeechToTextGateway`, `TextToSpeechGateway`, `SilenceDetector` | binarios |
| `assets-api` | Puente JSONL a `FunshiAssets`, agente pintor de pixel art, difusión local Pixel Art XL (`sd.cpp`) y pipeline híbrido | `AssetsClient`, `JsonlAssetsBridge`, `PixelArtAgent`, `DiffusionService`, `ImageModelCatalog`, `HybridPixelPipeline` | llm-api, binarios |
| `backend` · `rag.config` | Config persistida con migraciones, rutas del `app-home` | `AppConfig`, `AppPaths` | llm-api, voice-api |
| `backend` · `rag.retrieval` | Fuentes, fragmentos e índice BM25 | `KnowledgeBase`, `Chunker`, `Bm25Index`, `Sources` | — |
| `backend` · `rag.engine` | Arma el prompt (sistema, contexto, historial) y verifica citas | `RagEngine.prepare()`, `RagEngine.verify()`, `CitationVerifier` | retrieval, llm-api |
| `backend` · `rag.agent` | Bucle de tool calling, parser por prompt, sanitizador, permisos, herramientas | `AgentLoop.run()`, `ToolRegistry`, `ToolPermissions`, `ToolCallSanitizer`, `PromptToolParser` | llm-api |
| `backend` · `rag.mcp` | Servidores MCP por stdio como herramientas | `McpManager`, `McpConnector`, `StdioMcpConnection`, `McpToolAdapter` | agent |
| `backend` · `rag.store` · `rag.voice` | Árbol de chats en disco; catálogo de modelos de voz | `ChatStore`, `VoiceModelManager` | config |
| `uml` | Diagramas: modelo, parseo Mermaid, PlantUML, layout y SVG | `parsear()`, `extraerMermaid()`, `convertirPlantUml()`, `construirEscena()`, `SvgExporter` | — |
| `estructuras` | Estructuras de datos genéricas | `ArbolEnlazado`, `Cola`, `Pila`, `Heap`… | — |
| `frontend` · `app.chat` | Estado del chat y sus áreas (motor, catálogo, voz, permisos, títulos, imágenes) | `ChatViewModel` + extensiones | backend |
| `frontend` · `app.uml` | Pantalla Diagramas UML: pestañas, deshacer, sesión, contexto, panel de carpeta | `UmlState`, `DocumentoUml`, `PanelCarpeta` | uml, backend |
| `frontend` · resto | Ventana, barra lateral, pantallas de configuración, render de Markdown, código y matemática | `AppShell`, `Sidebar`, `MarkdownText`, `CodeBlock`, `MathRender` | backend |

El estado del frontend tiene **un solo dueño**, `ChatViewModel`. Como Kotlin no tiene
`partial class`, cada área vive en su archivo como funciones de extensión:

| Archivo | Área |
|---|---|
| `ChatViewModel.kt` | Estado, tema, envío, cola, cancelación, regeneración y edición |
| `ChatEngine.kt` | Arranque (`boot`), reinicio del gateway, documentación por motor |
| `ChatLibrary.kt` · `ChatTitle.kt` | Árbol de chats y carpetas; títulos automáticos |
| `ChatCatalog.kt` · `ChatProveedores.kt` · `ChatBinarios.kt` | Modelos GGUF, APIs remotas, claves y binarios |
| `ChatCommands.kt` · `ChatCommandCatalog.kt` | Comandos de barra y sus sugerencias |
| `ChatPermissions.kt` · `ChatTools.kt` | Permisos por chat; herramientas y MCP |
| `ChatImages.kt` | Imágenes adjuntas y quién las ve (visión) |
| `ChatVoice.kt` · `ChatVoiceModels.kt` · `ChatSherpa.kt` · `VozAnimo.kt` | Dictado, chat por voz, Modo voz, modelos y voces |
| `ChatUml.kt` | "Abrir en UML" desde un bloque de código |

Los miembros que usan varias áreas son `internal`: se ven dentro del módulo `frontend` y
no fuera de él.

## 4. Flujos principales

Los diagramas de secuencia de cada flujo están en
[uml/ArquitecturaUML.es.md](uml/ArquitecturaUML.es.md#3-diagramas-de-secuencia).

### 4.1 Arranque del motor

`boot()` corre en segundo plano y la UI se puede usar de inmediato. Los mensajes que se
envían antes de que el motor esté listo quedan en `pendingMessages`.

1. `KnowledgeBase.sync()` indexa la documentación global y la del motor activo.
2. `LlmService.start()` valida la config. En modo LOCAL descarga el modelo con su
   porcentaje y pide el `llama-server` a `GestorBinario`, que aplica la versión pendiente o
   baja la variante del equipo. Después `LocalServerManager` lo lanza en un puerto libre y
   espera `/health`.
3. Se crea `RagEngine`, se marca `ready` y se registran las herramientas MCP.
4. `processPendingMessages()` envía lo encolado.
5. En segundo plano se buscan versiones nuevas de los binarios, que se aplican en el
   próximo arranque.

### 4.2 Mensaje del chat con herramientas

`send()` agrega el mensaje y llama a `sendInternal()`. Ahí `RagEngine.prepare()` arma los
mensajes: el sistema, más el contexto recuperado si el chat está en modo Docs, más el
historial. Después `AgentLoop.run()` hace el bucle y emite `AgentEvent` (`Text`,
`ToolStart`, `ToolEnd`), que la UI pinta a medida que llegan.

Las llamadas a herramientas llegan de dos maneras, según el motor:

| Motor | Cómo llegan | Pieza |
|---|---|---|
| REMOTE (OpenAI-compatible) | El catálogo va en `tools[]`; el SSE trae `delta.tool_calls` que el gateway junta en un `LlmChunk.ToolCall` | `OpenAiCompatibleGateway` |
| LOCAL (`llama-server`) | El catálogo va en el prompt del sistema; el modelo escribe un bloque `tool_call` con JSON | `PromptToolParser` (incremental: retira el bloque del texto visible mientras llega) |

Toda llamada pasa por `ToolCallSanitizer`. El sanitizador es puro y sigue estos pasos:
1. quita los fences y el texto de alrededor;
2. recorta al objeto JSON externo;
3. parsea en modo leniente;
4. valida la forma `{"tool"|"name", "arguments"}`.

Si nada de eso funciona, el motivo vuelve al modelo como feedback.

| Regla del bucle | Comportamiento |
|---|---|
| Errores transitorios | JSON roto, herramienta desconocida o fallo al ejecutar **consumen una ronda** y vuelven como feedback; nunca se propagan |
| Cancelación | "Detener" corta la corrutina: `CancellationException` se propaga |
| Topes | 8 rondas; 2 reintentos de sanitización; 3 fallos de herramienta seguidos; timeout por herramienta (`tools.timeoutMs`) |
| Nunca perder el texto | Si el bucle se agota, se devuelve el texto visible acumulado |

### 4.3 Permisos de herramientas

Cada herramienta declara una `ToolCategory`: `NONE`, `FILES`, `WEB` o `MCP`. Los permisos
son por categoría, están **apagados por defecto** y se conceden **por chat**.
`ToolPermissions.authorize()` es la única puerta:

| Caso | Resultado |
|---|---|
| Categoría `NONE` o ya concedida | Pasa |
| Si no | `ctx.requestPermission()`: diálogo con resumen y argumentos → Permitir siempre / Una vez / Cancelar |
| Primera denegación | El modelo recibe "el usuario no autorizó"; no cuenta como fallo |
| El modelo insiste | Se deniega solo y el bucle corta |

El bucle corre en I/O y el diálogo en el hilo de la UI. Se unen con un
`CompletableDeferred`. Si se cancela con el diálogo abierto, el estado se limpia en
`NonCancellable`. Los permisos concedidos se guardan en el nodo del chat
(`StoredNode.grantedCats`).

### 4.4 Herramientas

| Herramienta | Categoría | Qué hace | Topes |
|---|---|---|---|
| `get_time` | NONE | Fecha y hora | — |
| `create_file` | FILES | Escribe un archivo de texto o código en `outputs/<chat>/` | 5 MB; nombre validado, extensión en lista blanca |
| `download_url` | FILES | Descarga a `outputs/<chat>/` (escribe `.part` y mueve al final) | 50 MB, 5 min |
| `latex_compile` | FILES | LaTeX → PDF con `pdflatex`/`xelatex`; devuelve PDF y `.tex` | 1 MB, 60 s |
| `web_search` | WEB | DuckDuckGo (HTML + instant answer) con respaldo en Wikipedia, detrás de `SearchProvider` | 8 resultados, 3 intentos |
| `web_fetch` | WEB | Página a texto legible (sin `script`/`style`, entidades en una pasada) | 2 MB, 20 s |
| `mcp__<servidor>__<tool>` | MCP | Herramienta de un servidor MCP | `mcp.timeoutMs` |

Los archivos que produce una herramienta viajan como `Artifact` hasta el mensaje
(`UiAttachment` → `StoredAttachment`) y se muestran como tarjeta con Abrir y Guardar.

### 4.5 Modo Docs y verificación de citas

En modo Docs `RagEngine.prepare()` recupera los fragmentos con BM25. Lo hace en el idioma
de la pregunta cuando hay documentos en ese idioma. El prompt exige responder sólo con
ese contexto y citar con `[n]`. Al terminar, `RagEngine.verify()` usa `CitationVerifier`,
que es determinista y no usa modelo ni red. Una cita queda respaldada si cumple alguno de
estos criterios:

| Criterio | Qué exige |
|---|---|
| Literal | El fragmento citado aparece en la fuente (normalizado: minúsculas, sin acentos ni puntuación) |
| Sin detalles inventados | Los nombres propios y los números de dos dígitos o más aparecen en la fuente ("DirectX 12" contra "Vulkan") |
| Paráfrasis | Al menos el 50 % de las palabras significativas aparecen en la fuente |

Si no cumple ninguno, la cita queda marcada como sin respaldo y la respuesta no se
descarta: decide el usuario.

El informe (`CitationReport`) se guarda con el mensaje y la UI lo muestra como distintivo.

### 4.6 Servidores MCP

`McpManager.refresh()` conecta cada servidor habilitado mediante `McpConnector` y arma un
`McpToolAdapter` por herramienta. Un servidor caído no impide que funcionen los demás. El
cliente por stdio sigue este ciclo:
1. `initialize`;
2. `notifications/initialized`;
3. `tools/list`;
4. `tools/call`.

Los mensajes son JSON en una línea. Las líneas que no son JSON se ignoran, y las
peticiones del servidor se responden con `-32601`. El cliente lee stderr en segundo plano
y cada petición tiene timeout. Cuando el timeout vence, se avisa con
`notifications/cancelled`.

### 4.7 Voz

La voz es el chat de siempre con otra entrada y otra salida. Por eso RAG, herramientas,
permisos, citas y persistencia funcionan igual.

| Pieza | Responsabilidad |
|---|---|
| `Microphone` / `Playback` | Captura y reproducción con `javax.sound.sampled` |
| `SilenceDetector` | Fin de la frase por energía RMS; estima el piso de ruido con los primeros ~300 ms |
| `AudioResampler` · `AudioNormalizer` | 16 kHz mono PCM 16 con filtro anti-aliasing; pico a ~-3 dBFS (funciones puras) |
| `SpeechToTextGateway` | `OpenAiSpeechToText` (remoto) o `WhisperCliSpeechToText` (local) |
| `TextToSpeechGateway` | `OpenAiTextToSpeech`, `SystemTextToSpeech` o `SherpaTextToSpeech` (voces neuronales locales) |
| `VoiceSession` | Escuchar → transcribir; no sabe qué es un chat |
| `LectorEnVoz` | Lee por frases: sintetiza la siguiente mientras suena la actual |

El enganche con el chat es un solo punto: `ChatViewModel.voiceAnswer`, que `sendInternal()`
completa al terminar la respuesta. El ciclo es **semidúplex**: el micrófono se cierra
mientras suena la respuesta, así no se escucha a sí mismo.

El **Modo voz** (`Screen.VOICE`) prepara la sesión al entrar, abre el micrófono recién con
Comenzar y libera todo al salir. Si el modelo tarda más de 1,2 s, suena una muletilla ya
sintetizada. El gatito (`GatitoAvatar`) es un canvas puro que cambia de ánimo por reglas
(`animoDe()`, con histéresis de 2,5 s) y mueve la boca con el nivel real del audio.

### 4.8 Diagramas UML

El camino es siempre **texto → parseo → modelo → layout → `Escena` → salida**:

1. `parsear()` valida la cabecera (`classDiagram`, `sequenceDiagram`, `stateDiagram-v2`,
   `graph`/`flowchart`) y tolera líneas desconocidas como avisos. Si no reconoce nada,
   devuelve el error con su línea.
2. `construirEscena()` ubica las cajas por capas y resuelve las aristas. Las aristas que
   saltean capas bordean por canales y las etiquetas no se pisan. En los diagramas de
   clases todas las relaciones arman las capas (el padre, la interfaz o el todo arriba;
   en uso y asociación, arriba quien usa). Cada capa se ordena por baricentro y cada caja
   se corre bajo sus vecinas, para que las flechas bajen casi rectas. Entre dos capas,
   cada caja de arriba tiene su propio carril horizontal, y las flechas que llegan a una
   misma caja entran por puntos distintos de su borde.
3. La vista previa pinta la `Escena` con los colores del tema. Si el texto tiene errores,
   se sigue viendo la última escena válida.
4. `SvgExporter` serializa la misma escena. El PNG la pinta a 2x con `renderComposeScene`
   y Skia. Las tres salidas comparten medidas.

La pantalla trabaja con **pestañas** (`DocumentoUml`). Cada pestaña tiene su texto, su
escena, su zoom, su ruta y su historial de deshacer:
- el historial agrupa la escritura por palabra y guarda hasta 200 pasos;
- la sesión se autoguarda en `uml/sesion/` con un debounce de 700 ms y se restaura al volver;
- "Abrir" acepta archivos y carpetas enteras;
- PlantUML se convierte a Mermaid y de un Markdown se toma el primer bloque.

**IA y contexto.**
- "Generar" y "Corregir" piden un único bloque Mermaid y lo aplican **sólo si parsea**, en
  la pestaña que hizo el pedido. El texto anterior se archiva en `uml/historial/`.
- "Contexto" adjunta archivos y carpetas de código como bloques con ruta relativa.
- Las carpetas se recorren sin entrar en `.git` ni en `build` y respetando el `.gitignore`.
- Los topes son 40 archivos, 32 KB por archivo y 128 KB en total.
- Si una carpeta no entra entera, se abre el panel para elegir qué cargar, o "Truncar"
  aplica la regla automática: primero los diagramas y después los archivos más chicos.

### 4.9 Render del chat

`app.ui` tiene su propio render, sin dependencias externas:
- `Markdown.kt` arma un árbol de `MdNode` y lo pinta con `AnnotatedString`.
- `CodeBlock.kt` resalta por lenguaje y tiene Copiar, "Guardar como…" (con la extensión
  real) y "Abrir en UML" para los bloques `mermaid` y `plantuml`.
- `MathRender.kt` dibuja TeX con JLaTeXMath en memoria: `$…$` en línea y `$$…$$` en
  bloque. Un `$` sin cerrar, o uno de cierre seguido de un dígito (`$5 y $10`), se toma
  como texto: así ni los precios ni el streaming rompen la prosa.

## 5. Concurrencia

| Componente | Dispatcher / hilo | Responsabilidad |
|---|---|---|
| `ChatViewModel.scope` | `Dispatchers.Main` (Swing) | Estado de la UI y corrutinas de vida larga |
| `KnowledgeBase.sync` | `Dispatchers.IO` | Disco y descarga de repos |
| `HuggingFaceDownloader`, `GestorBinario`, `GestorVoces` | `Dispatchers.IO` | Descargas reanudables, sha256, extracción |
| `LocalServerManager` | `Dispatchers.IO` | Proceso `llama-server` y `/health` |
| `RagEngine.prepare` / `AgentLoop.run` | `Dispatchers.IO` | Streaming HTTP y herramientas |
| `McpManager.refresh` | `Dispatchers.IO` + `Mutex` | Conexiones serializadas; lector de stdout y drenado de stderr por servidor |
| Audio y motores de voz | `Dispatchers.IO` | Captura, reproducción, procesos `whisper-cli` y `sherpa-onnx` |
| `UmlState` | `Main` + `IO` | Autoguardado con debounce, lectura de archivos y carpetas, pedido a la IA con timeout de 120 s |
| `JFileChooser` | EDT de Swing | Abrir, guardar y adjuntar |

Reglas:

- Todo I/O bloqueante va a `Dispatchers.IO`. La UI nunca espera a la red ni al disco.
- Una respuesta en curso guarda el chat de origen. Si el usuario cambia de chat, los
  eventos no tocan el chat nuevo. Lo mismo pasa con la IA de UML y su pestaña.
- La cancelación siempre se propaga. Los estados que hay que limpiar se limpian en
  `NonCancellable`.

## 6. Binarios externos

`GestorBinario` aplica la misma política a `llama-server`, `whisper-cli` y
`sherpa-onnx-offline-tts`:

| Situación | Qué hace |
|---|---|
| Primera vez | Detecta el hardware **antes** de bajar (`DetectorHardware`: GPUs, driver NVIDIA, CUDA, ROCm, Vulkan) y elige la variante (`cuda-13`/`cuda-12`, `vulkan`, `rocm`, `cpu`); se puede fijar a mano |
| Versión nueva | Con el motor andando, se baja como *pendiente*; el próximo arranque la activa y guarda la anterior como respaldo |
| Falla por la versión | `clasificarFallo()` la marca **rota**, vuelve a la anterior y nunca la reinstala; si era la única, baja una más vieja (hasta 5 atrás) |
| Falla por la variante de GPU | Descarta la variante en este equipo y baja la siguiente del mismo tag |
| Falla ajena (modelo, memoria, puerto) | No toca la versión |

El estado vive en `bin/<proyecto>/installed.json` (`Registro`): activa, anterior,
pendiente, rotas y variantes descartadas. Las descargas son reanudables y se verifican con
sha256. Ver el diagrama de estados en
[uml/ArquitecturaUML.es.md](uml/ArquitecturaUML.es.md#4-diagramas-de-estados).

## 7. Datos en disco

Todo vive en `app-home` (ver [PROJECT_STRUCTURE.md](PROJECT_STRUCTURE.md#directorio-de-trabajo-app-home)).

| Archivo | Contenido | Cómo se escribe |
|---|---|---|
| `config/app-config.json` | Secciones `llm`, `rag`, `tools`, `outputs`, `latex`, `mcp`, `voice`, `ui` | Atómico; migraciones por `configVersion` |
| `config/credentials.json` | Una clave por proveedor; admite `{env:VAR}` y `{file:ruta}` | Permisos 600; la UI sólo ve `masked()` |
| `config/chats.json` | Árbol `StoredNode`: carpetas, chats, mensajes, tarjetas de herramientas, adjuntos, citas, permisos | Atómico con `.bak` del guardado anterior |
| `uml/sesion/` | `sesion.txt` (activa y una línea por pestaña) + `<id>.mmd` | Índice al final, con movimiento atómico |
| `uml/historial/` | Versiones `<fecha>-<slug>.mmd`, últimas 12 | Poda al archivar |

**Migraciones.** Cada cambio de esquema sube `configVersion` y tiene su migración con
test. La regla es que una instalación migrada se comporte igual que antes: lo nuevo entra
apagado o con los valores que tenía el código. Si una migración necesita escribir otro
archivo (por ejemplo, las claves pasan a `credentials.json`), lo escribe **antes** de
borrar el dato viejo. Si no puede escribirlo, no migra y lo reintenta en el próximo
arranque.

**Compatibilidad hacia atrás.** Los chats y sesiones viejos se siguen leyendo: los campos
que faltan toman su valor por defecto, y una línea dañada se saltea sin impedir que abra
la pantalla.

## 8. Errores y resiliencia

```kotlin
class LlmException(
    val code: LlmErrorCode,
    override val message: String,
    val retryable: Boolean = false,
    override val cause: Throwable? = null,
) : Exception(message, cause)
```

- `LlmErrorCode`: `SIN_CUOTA`, `CLAVE_INVALIDA`, `TIMEOUT`, `NO_CONFIGURADO`,
  `MODELO_NO_DISPONIBLE`, `CONTEXTO_AGOTADO`, `DESCARGA_FALLIDA`, `SERVIDOR_CAIDO`,
  `CANCELADO` y `DESCONOCIDO`.
- Con `retryable = true` la UI ofrece "Reintentar". Si no, pide una acción: revisar la
  config, la clave o el modelo.
- La voz repite el patrón con `VoiceException` + `VoiceErrorCode` (`CONFIG_INVALIDA`,
  `MICROFONO_NO_DISPONIBLE`, `TRANSCRIPCION_FALLIDA`, `SINTETESIS_FALLIDA`…). Si falta un
  motor, el error trae la guía de instalación.
- `LocalServerManager` guarda los últimos 40 KB de `llama-server.log` y los adjunta al
  error.
- Los errores del modelo en el tool calling **no son excepciones**: son feedback que
  vuelve al modelo.
- La IA de UML nunca deja el editor en un estado roto. Si la respuesta no trae un
  diagrama que parsee, el texto actual no se toca y el aviso lo dice.

## 9. Puntos de extensión

1. **Herramienta nueva**: implementar `Tool` (con su `ToolCategory`) y registrarla en
   `ChatViewModel.tools`. Si produce archivos, devolverlos como `Artifact`.
2. **Fuente de documentación nueva**: una clase como `GithubDocsSource` o
   `LocalDocsSource` que entregue documentos, sumada en `KnowledgeBase.sync()`.
3. **Proveedor LLM nuevo**: implementar `LlmGateway`; los compatibles con OpenAI ya
   entran por `OpenAiCompatibleGateway`.
4. **Motor de voz nuevo**: implementar `SpeechToTextGateway` o `TextToSpeechGateway` y
   elegirlo en `VoiceService`.
5. **Transporte MCP nuevo**: implementar `McpConnector`. El resto de la app no cambia.
6. **Binario nuevo**: un descriptor de releases en `binarios.Releases` reutiliza toda la
   política de versiones.
7. **Pantalla nueva**: un valor en `Screen`, su caso en `AppShell` y el destino en
   `Sidebar`.
8. **Tipo de diagrama nuevo**: una variante de `UmlDiagram`, su parseo en `MermaidCodec`
   y su layout en `construirEscena()`. La vista previa, el SVG y el PNG salen solos.

## 10. Convenciones de código

- Kotlin con estilo oficial. Código, nombres y textos de la UI en español rioplatense.
  Sin emojis en el código ni en la UI.
- Un archivo por responsabilidad. La lógica que decide va en funciones puras con test,
  aunque viva en el frontend (`UmlSeleccionCarpeta.kt`, `ChatSearch.kt`, `VozAnimo.kt`).
- I/O bloqueante en `Dispatchers.IO`; la UI sólo en el hilo principal.
- Errores tipados con código y `retryable`; nada de resultados vacíos silenciosos.
- Escritura de archivos importantes en forma atómica: temporal + movimiento.
- Tests JUnit 5 por módulo con el mismo paquete que el código (ver [TESTING.md](TESTING.md)).
