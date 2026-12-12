# Testing — FunshiEngineAI

Tests JUnit 5 sobre Gradle: un test por comportamiento y ninguna dependencia de la red,
de modelos reales ni de binarios instalados.

## Cómo correrlos

```bash
./gradlew test                 # todos los módulos
./gradlew :backend:test        # un módulo
./gradlew :backend:test --tests "rag.agent.ToolPermissionsTest"
./gradlew check                # tests + verificaciones
```

Los informes quedan en `<módulo>/build/reports/tests/test/index.html`.

### Pruebas de tiempos

```bash
./gradlew perfTest             # backend y uml
./gradlew :backend:perfTest    # un módulo
```

Las pruebas marcadas con `@Tag("perf")` (`rag.perf.RendimientoRagTest` y
`uml.perf.RendimientoUmlTest`) no corren con `test` ni en la CI, porque los tiempos dependen de
la máquina. Miden el índice BM25 con 20.000 fragmentos (y el recorrido lineal anterior como
referencia), el troceado de 2.000 documentos y el layout de diagramas de clases grandes, e
imprimen una línea `[perf]` por medición. No fallan por tiempo: sirven para comparar antes y
después de un cambio en la misma máquina.

## Dónde viven

Cada módulo tiene sus tests en `src/test/kotlin/`, con el mismo paquete que el código que
prueban. Así un test puede usar los miembros `internal` del módulo.

| Módulo | Archivos | Tests | Qué cubre |
|---|---|---|---|
| `binarios` | 6 | 51 | Hardware y variantes, releases, clasificación de fallos, política de versiones |
| `llm-api` | 5 | 56 | Config, gateway SSE y tool calls, claves por proveedor, proveedores, imágenes |
| `voice-api` | 13 | 81 | Audio, silencio, sesión, lector por frases, motores locales, catálogos |
| `assets-api` | 2 | 21 | Agente pintor, difusión, pipeline híbrido y el puente con `FunshiAssets --serve-jsonl` contra un proceso real |
| `backend` | 28 | 340 | Agente y herramientas, permisos, sanitizador, MCP, RAG, citas, config, chats, worker de assets y contrato con FunshiAssets |
| `uml` | 1 | 20 | Parseo Mermaid de los cuatro tipos, avisos, errores, extracción de bloques y layout |
| `frontend` | 25 | 162 | Lógica pura de la UI: chats, búsqueda, comandos, imágenes, voz, tema, render, UML, assets |
| `estructuras` | 5 | 30 | Árbol de chats, árbol binario, lista, pila, cola, heap y cola de prioridad |

**Total: 746 tests** (los parametrizados corren una vez por caso).

## CI

`.github/workflows/ci.yml` corre en cada push a `main` y en cada pull request, en Linux y en
Windows:

| Job | Qué hace |
|---|---|
| Pruebas | `./gradlew --continue test` en todos los módulos. Si falla, sube los informes HTML. |
| Worker empaquetado | Arma la app con su runtime (`:frontend:createDistributable`, como el release) y le habla al worker `--asset-worker` igual que FunshiEngineAssets: una línea, stdin cerrado, primera línea de stdout (`.github/scripts/probar_worker.py`). |
| Contrato con FunshiAssets | Compila FunshiEngineAssets en la versión de `FUNSHI_ASSETS_REF` y corre `ContratoFunshiAssetsTest` contra ese `FunshiAssets`. Revisa que el contrato haya corrido y no se haya salteado. |

`release.yml` sigue igual: en tags `v*` vuelve a probar, empaqueta y publica.

El contrato también se puede correr a mano con un `FunshiAssets` compilado:

```bash
FUNSHI_ASSETS_EXE=/ruta/a/FunshiAssets ./gradlew :backend:test --tests "rag.assets.ContratoFunshiAssetsTest"
```

Sin `FUNSHI_ASSETS_EXE`, esas pruebas se saltean.

Los nombres de los tests llevan tildes: para compilarlos hace falta un locale UTF-8
(`LANG=C.UTF-8` en Linux). Los runners de GitHub ya lo tienen.

Cada módulo declara su configuración de tests en su `build.gradle.kts`: la misma versión de
JUnit, `useJUnitPlatform()` y `java.awt.headless=true`.

## Cómo se aíslan

Ningún test sale de la máquina ni espera a un servicio. Lo que en producción es red,
proceso o hardware se reemplaza por un doble inyectado:

```mermaid
graph LR
    subgraph Produccion [En producción]
        direction TB
        P1["API remota (HTTPS)"]
        P2["Servidor MCP (proceso)"]
        P3["Micrófono y parlantes"]
        P4["GitHub (releases)"]
        P5["Comandos del sistema<br/>(nvidia-smi, vulkaninfo…)"]
        P6["pdflatex"]
        P7["whisper-cli / sherpa-onnx"]
    end

    subgraph Tests [En los tests]
        direction TB
        T1["HttpServer local del JDK"]
        T2["McpProcess en memoria<br/>o FakeMcpServer en la misma JVM"]
        T3["MicrophoneCapture y AudioPlayback falsos"]
        T4["FuenteReleases con Red falsa"]
        T5["Sistema falso"]
        T6["Motor LaTeX inyectado"]
        T7["Ejecutable simulado"]
    end

    P1 -.-> T1
    P2 -.-> T2
    P3 -.-> T3
    P4 -.-> T4
    P5 -.-> T5
    P6 -.-> T6
    P7 -.-> T7
```

El frontend no abre ventanas: se prueba la lógica que vive en funciones puras (orden,
recorte, parseo, búsqueda), y Compose queda para la verificación manual.

## Reglas

1. **Deterministas.** Un test no toca la red, no lee el reloj y no depende del disco del
   usuario: usa temporales que se borran al final. El reloj se inyecta (`ahoraMs`,
   `TimeProvider`) igual que la búsqueda del motor de LaTeX o los comandos del sistema.
2. **Un comportamiento por test.** El nombre dice qué tiene que pasar, en español:
   ``fun `el nombre no puede traer rutas`()``.
3. **Fallar es información.** El mensaje de un test que falla explica qué se esperaba y
   qué se obtuvo.
4. **Sin esperas.** Nada de `Thread.sleep` ni de esperar a un servicio externo. Los
   timeouts se inyectan.
5. **Lo que decide, se prueba.** Si una pieza de la UI toma una decisión (qué archivos
   entran al contexto, qué pestaña queda activa al cerrar), esa decisión se saca a una
   función pura con su test.

## Tests por módulo

### binarios

| Test | Por qué existe |
|---|---|
| `HardwareYVariantesTest` | GPUs, driver y Vulkan se detectan con salidas de `vulkaninfo`, `lspci` y `nvidia-smi`, y la variante elegida es la que corresponde (CUDA 13 o 12, Vulkan, CPU) |
| `FuenteReleasesTest` | Los borradores nunca se usan y las prerelease sólo si el proyecto las publica así; las consultas comparten la caché |
| `FallosTest` | `clasificarFallo` separa la culpa de la versión, de la variante, del modelo, de la memoria y del puerto |
| `GestorBinarioTest` | La política completa: instalar, activar la pendiente, volver a la anterior, marcar rota, descartar variante y no reinstalar lo roto |
| `DescriptorSherpaTest` | Los assets de sherpa-onnx se eligen bien por plataforma |
| `ProcesoAdministradoTest` | Un programa externo devuelve stdout y stderr con su código, y al vencer el plazo o cancelar la espera muere junto con sus hijos |
| `PerfilCompartidoTest` | El hardware se detecta una vez por proceso y `forzar` vuelve a detectarlo |

### llm-api

| Test | Por qué existe |
|---|---|
| `LlmConfigTest` | La config rota se avisa antes de chatear |
| `OpenAiCompatibleGatewayTest` | El SSE se parsea; los `tool_calls` fragmentados se juntan en una llamada; los errores HTTP (401, 429, 400 por contexto, 500, caído) se clasifican. Contra un servidor HTTP local |
| `CredentialStoreTest` | Una clave por proveedor, `{env:}` y `{file:}`, enmascarado, y una migración que nunca pisa una clave existente |
| `ProvidersTest` | La URL de cada API se asocia a su proveedor y a su clave |
| `ImagePrepTest` | Las imágenes se achican a JPEG y respetan el tope por proveedor |

### assets-api

| Test | Por qué existe |
|---|---|
| `PixelArtEngineTest` | El agente pintor con tool calls nativas y por prompt, el importador de LoRA y la receta de difusión del pipeline híbrido |
| `JsonlAssetsBridgeTest` | El puente con `FunshiAssets --serve-jsonl` contra un proceso real (`FakeFunshiAssets` en otra JVM): ida y vuelta, variables de entorno, `ok:false`, respuesta no JSON, `\r\n` de Windows, reinicio con reintento, ejecutable inexistente, cierre, timeout real con un proceso colgado, cancelación, stderr que no traba y su última línea en el error |
| `JsonlChannelTest` | El canal por `id`: respuestas en otro orden, ruido e ids desconocidos, objeto sin `id`, demasiado ruido y fin de la entrada |

### voice-api

| Test | Por qué existe |
|---|---|
| `WavCodecTest` · `AudioResamplerTest` · `AudioNormalizerTest` | El audio llega a whisper como 16 kHz mono PCM 16, sin saturar |
| `SilenceDetectorTest` | El silencio cierra la frase, el ruido corto no cuenta y el piso de ruido se calibra |
| `VoiceSessionTest` | Escuchar → transcribir → hablar con dobles: el micrófono se cierra al terminar y un fallo vuelve como error |
| `LectorEnVozTest` | Se lee por frases y se sintetiza la siguiente mientras suena la actual; detener corta todo |
| `TextoParaVozTest` | El Markdown se limpia antes de leerlo (código, enlaces, tablas) |
| `VoiceConfigTest` · `VoiceServiceTest` | Validación fail-fast y elección de motor según la config |
| `WhisperCliSpeechToTextTest` · `WhisperManagerTest` | La llamada a `whisper-cli` y dónde se busca el binario |
| `SherpaTest` · `VoiceModelsTest` | Catálogo de voces y de modelos de dictado |

### backend

| Test | Por qué existe |
|---|---|
| `ToolPermissionsTest` | Si la puerta de permisos deja pasar algo, la app escribe archivos o sale a internet sin consentimiento |
| `AgentLoopTest` | Qué se ejecuta, qué vuelve al modelo, cuándo se corta (permiso denegado, fallos seguidos, timeout) y que la cancelación se propague |
| `ToolCallSanitizerTest` · `PromptToolParserTest` | JSON roto del modelo y el protocolo por prompt con el stream partido en cualquier punto |
| `ToolRegistryTest` | El registro distingue el origen y reemplaza las herramientas MCP en caliente |
| `FileToolsTest` · `WebToolsTest` · `LatexToolTest` | Las herramientas escriben sólo en la carpeta del chat, el HTML sale limpio y LaTeX se prueba con un motor falso |
| `McpStdioClientTest` | El cliente MCP contra un servidor falso en memoria: handshake, herramientas, llamada, binarios, `isError`, timeout, ruido en stdout y cierre |
| `McpStdioProcessTest` | El mismo protocolo contra un proceso real: la JVM del test hace de servidor (`FakeMcpServer`) |
| `McpManagerTest` · `McpToolAdapterTest` | Varios servidores con un conector falso; una herramienta remota se comporta como una propia |
| `ChunkerTest` · `Bm25IndexTest` · `KnowledgeBaseTest` | Troceado por secciones, orden de relevancia y carga de las fuentes |
| `Bm25EquivalenciaTest` | El índice invertido devuelve los mismos fragmentos, en el mismo orden y con el mismo puntaje que el recorrido lineal anterior (`Bm25IndexLineal`, que queda en los tests como referencia) |
| `DeferredWriterTest` | El guardado en segundo plano junta escrituras seguidas, `writeNow` gana a una pendiente y `flush` no pierde nada al cerrar |
| `IdiomaTest` | El idioma de documentos y preguntas, y una sola versión por documento traducido |
| `RagEngineTest` | Lo que ve el modelo: contexto numerado, historial recortado y prompt de sistema |
| `CitationVerifierTest` | Cita literal, paráfrasis, nombre o número inventado, fuente inexistente y respuesta sin citas |
| `PerfilTest` | La identidad del asistente, y que un prompt de Docs viejo se reconozca y se reemplace |
| `ConfigMigrationTest` · `ModelsDirMigrationTest` | Una config vieja se comporta igual después de migrar |
| `ChatStoreTest` | Los chats sobreviven al reinicio: árbol, adjuntos, permisos y formato viejo |
| `ResolvedVoiceTest` · `VoiceModelManagerTest` | La voz hereda URL y clave del motor cuando corresponde; catálogo y descarga de modelos de voz |
| `AssetWorkerTest` | El protocolo JSONL de `--asset-worker` con dependencias falsas: capacidades, eco del `id`, líneas vacías y rotas, `unknown_command`, `invalid_request`, `missing_funshi_assets`, `worker_error`, límites de tamaño, preset de paleta, `pixel.generate_agent` completo con un LLM con guion, respuestas en UTF-8 con `\n` aunque la salida use otra codificación y la misma versión que la app |
| `AssetWorkerProcesoTest` | El worker como proceso real, usado como lo usa FunshiEngineAssets: una línea, stdin cerrado, stdout con una sola línea en UTF-8 y con `\n` (la JVM arranca con codificación y fin de línea de Windows) y salida con código 0 |
| `ContratoFunshiAssetsTest` | Contra el `FunshiAssets` real (solo con `FUNSHI_ASSETS_EXE`): versión, presets, `pixel.render` y el worker pintando de punta a punta |

### uml

| Test | Por qué existe |
|---|---|
| `NivelesTest` | Los niveles del layout salen por el camino más largo, un ciclo se corta y una cadena de 20.000 nodos no desborda la pila |
| `MermaidCodecTest` | Los cuatro tipos se parsean, las líneas desconocidas son avisos, los errores llevan su línea y `extraerMermaid` toma el bloque correcto. En el layout, ninguna flecha de clases atraviesa una caja y dos padres no comparten carril |

### frontend

| Test | Por qué existe |
|---|---|
| `MarkdownTest` · `MathRenderTest` · `ScrollbarKeysTest` | Lo que escribe el modelo se ve bien, `$` suelto incluido; el scroll con teclado no se pasa del tope |
| `ChatMessagesTest` · `ChatTreePersistTest` | Lo que se ve en el chat es lo que se guarda |
| `ChatSearchTest` · `ChatTreeSearchTest` | La búsqueda exige todos los términos, rankea y resalta |
| `ChatTitleTest` · `ChatCommandSuggestionsTest` | Títulos automáticos y sugerencias de comandos |
| `ChatImagesTest` · `ChatVisionTest` | Adjuntos de imagen y quién los ve |
| `ChatVoiceTest` · `VozAnimoTest` · `GatitoPixelTest` | Texto para leer, ánimo del avatar con histéresis y su dibujo |
| `ModelKindsTest` · `McpArgsTest` · `ThemeTest` | Modelos de voz separados de los de chat, argumentos MCP y esquema de color |
| `UmlPestaniasTest` · `UmlDeshacerTest` · `UmlTrabajoTest` | Pestañas (incluso cerrar todas, y las que se llaman igual se distinguen por carpeta), deshacer por palabra, sesión e historial |
| `UmlAbrirCarpetaTest` | Abrir una carpeta: diagramas primero, sin duplicados y con tope |
| `UmlContextoTest` · `UmlCarpetasContextoTest` · `UmlSeleccionCarpetaTest` | Recorrido con `.gitignore`, topes de contexto y el panel de carpeta (marcar, truncar, compactar rutas) |

### estructuras

| Test | Por qué existe |
|---|---|
| `ArbolEnlazadoTest` | Sostiene el árbol de chats y carpetas: orden de los hijos, tamaño al quitar subárboles, mover con índice y no meter un nodo dentro de sí mismo |
| `ArbolBinarioEnlazadoTest` · `ListaDETest` · `PilaColaTest` · `HeapTest` | El resto de las estructuras: enlaces en los dos sentidos, extremos, orden de salida y prioridades |

## Hallazgos sin arreglar

Comportamientos que las pruebas encontraron y que todavía no se cambiaron. Las pruebas no los
dan por buenos ni fallan por ellos: cuando se arreglen, se suma la prueba que corresponda.

1. `ArbolEnlazado` y `ListaDE` no revisan que una posición siga en la estructura. En
   `ListaDE`, quitar dos veces el mismo nodo descuenta el tamaño dos veces. En `ArbolEnlazado`,
   `remove` sobre un nodo ya quitado lo toma por la raíz (no tiene padre) y deja el árbol
   vacío.

