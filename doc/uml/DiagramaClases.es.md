# Diagramas de Clases - FunshiEngineAI

Clases principales de cada módulo, con sus atributos y métodos públicos. Complementa a
[ArquitecturaUML.es.md](ArquitecturaUML.es.md) (capas, secuencias, estados) y a
[../ARQUITECTURA.md](../ARQUITECTURA.md) (texto).

Convenciones:
- **Idioma**: español (los nombres de código se dejan como están)
- **Formato**: Mermaid `classDiagram`
- **Relaciones**:
  - `<|--` herencia o implementación
  - `*--` composición (la parte no vive sin el todo)
  - `o--` agregación
  - `-->` asociación (tiene una referencia)
  - `..>` dependencia (la usa sin guardarla)
- `<<interface>>`, `<<sealed>>`, `<<object>>`, `<<enum>>` y `<<data>>` marcan el tipo de Kotlin
- `<<funciones>>` agrupa funciones de nivel superior de un archivo
- Se muestran sólo los miembros que importan para entender el diseño; los privados no aparecen

## 1. binarios

```mermaid
classDiagram
    class GestorBinario {
        +descriptor: DescriptorRelease
        +base: Path
        +plataforma: Plataforma
        +registro() Registro
        +candidatas() List~String~
        +listo() BinarioListo?
        +prepararArranque(progreso) Path
        +reportarExito(ejecutable)
        +reportarFallo(ejecutable, codigo, log) AccionFallo
        +buscarActualizacion(progreso) Actualizacion
        +olvidarDescarte(variante)
    }
    class DescriptorRelease {
        <<interface>>
        +id: String
        +repo: String
        +ejecutable: String
        +tagValido(tag) Boolean
    }
    class DescriptorLlama { <<object>> }
    class DescriptorWhisper { <<object>> }
    class DescriptorSherpa { <<object>> }
    class Registro {
        <<data>>
        +activa: Instalada?
        +anterior: Instalada?
        +pendiente: Instalada?
        +rotas: List~Rota~
        +variantesDescartadas: List~Descartada~
        +estaRota(tag, variante) Boolean
        +leer(base)$ Registro
        +escribir(base, registro)$
    }
    class Instalada {
        <<data>>
        +tag: String
        +variante: String
        +ejecutable: String
        +validada: Boolean
    }
    class DetectorHardware {
        +detectar() PerfilHardware
    }
    class PerfilHardware { <<data>> }
    class Sistema {
        <<interface>>
    }
    class SistemaReal { <<object>> }
    class AccionFallo {
        <<sealed>>
    }
    class Reintentar { <<data>> }
    class Rendirse { <<data>> }
    class Actualizacion {
        <<sealed>>
    }
    class Fallos {
        <<funciones>>
        +clasificarFallo(codigo, log) CausaFallo
    }

    DescriptorRelease <|-- DescriptorLlama
    DescriptorRelease <|-- DescriptorWhisper
    DescriptorRelease <|-- DescriptorSherpa
    Sistema <|-- SistemaReal
    AccionFallo <|-- Reintentar
    AccionFallo <|-- Rendirse
    GestorBinario --> DescriptorRelease
    GestorBinario ..> Registro : lee y escribe
    Registro *-- Instalada
    GestorBinario ..> DetectorHardware
    DetectorHardware ..> Sistema
    DetectorHardware ..> PerfilHardware : crea
    GestorBinario ..> Fallos
    GestorBinario ..> AccionFallo : devuelve
    GestorBinario ..> Actualizacion : devuelve
```

## 2. llm-api

```mermaid
classDiagram
    class LlmGateway {
        <<interface>>
        +chatStream(messages, tools) Flow~LlmChunk~
        +chatText(messages) Flow~String~
        +chat(messages) String
        +listModels() List~String~
        +close()
    }
    class OpenAiCompatibleGateway {
        -baseUrl: String
        -apiKey: String
        -model: String
        -thinking: String
    }
    class LlmChunk {
        <<sealed>>
    }
    class Text {
        <<data>>
        +delta: String
    }
    class ToolCall {
        <<data>>
        +id: String
        +name: String
        +argsJson: String
    }
    class ToolSpec {
        <<data>>
        +name: String
        +description: String
        +parametersSchema: String
    }
    class ChatMessage {
        <<data>>
        +role: String
        +content: String
        +toolCallId: String?
        +images: List~String~
    }
    class LlmService {
        +credentials: CredentialStore
        +gestorMotor: GestorBinario
        +start(onStatus, onSetup, onDownload) LlmGateway
        +remoteGateway(...) LlmGateway
        +buscarActualizacionMotor() Actualizacion?
        +stop()
    }
    class LocalServerManager {
        +boundPort: Int
        +start(model, onStatus, onSetup, mmproj)
        +stop()
    }
    class LlmConfig {
        <<data>>
        +mode: LlmMode
        +remoteBaseUrl: String
        +hfRepo: String
        +hfFile: String
        +validate(keyAvailable) List~String~
    }
    class LlmMode {
        <<enum>>
        LOCAL
        REMOTE
    }
    class ModelManager {
        +entries() List~ModelEntry~
        +download(...)
        +cancelDownload()
        +activate(preset)
        +addModel(preset)
        +addApi(preset)
    }
    class HuggingFaceDownloader {
        +ensureModel(...) Path
        +searchRepos(...)$
        +listGgufFiles(repo, token)$
    }
    class CredentialStore {
        +keyFor(baseUrl) String
        +masked(keyId) String
        +set(keyId, value)
        +inHome(home)$ CredentialStore
    }
    class ImagePrep {
        <<object>>
        +preparar(bytes, ladoMaximo, bytesMaximos) ByteArray
        +dataUrl(jpg) String
    }
    class LlmException {
        +code: LlmErrorCode
        +retryable: Boolean
    }

    LlmGateway <|-- OpenAiCompatibleGateway
    LlmChunk <|-- Text
    LlmChunk <|-- ToolCall
    LlmGateway ..> LlmChunk : emite
    LlmGateway ..> ChatMessage
    LlmGateway ..> ToolSpec
    LlmService --> CredentialStore
    LlmService --> LocalServerManager
    LlmService ..> LlmGateway : crea
    LlmService ..> LlmConfig
    LlmConfig --> LlmMode
    LocalServerManager --> GestorBinario
    ModelManager ..> HuggingFaceDownloader
    LlmService ..> LlmException : lanza
```

## 3. voice-api

```mermaid
classDiagram
    class SpeechToTextGateway {
        <<interface>>
        +transcribe(clip) Transcription
    }
    class TextToSpeechGateway {
        <<interface>>
        +synthesize(text, options) AudioClip
    }
    class OpenAiSpeechToText
    class WhisperCliSpeechToText
    class OpenAiTextToSpeech
    class SystemTextToSpeech
    class SherpaTextToSpeech
    class MicrophoneCapture {
        <<interface>>
        +open(sampleRate) AudioFormat
        +read() ByteArray
        +close()
    }
    class AudioPlayback {
        <<interface>>
        +play(clip)
        +stop()
    }
    class AudioLevelSource {
        <<interface>>
        +nivel() Float
    }
    class JdkMicrophoneCapture
    class JdkAudioPlayback
    class SilenceDetector {
        +calibrar(pcm)
        +reset()
        +push(pcm, sampleRate) Decision
    }
    class AudioResampler {
        <<object>>
        +toMono(pcm, channels) ByteArray
        +resample(pcm, fromRate, toRate) ByteArray
    }
    class AudioNormalizer {
        <<object>>
        +normalizar(pcm) ByteArray
    }
    class VoiceSession {
        +listen() ListenResult
        +speak(text) Boolean
        +stop()
        +nivel() Float
    }
    class ListenResult {
        <<sealed>>
        Text
        Silence
        Failed
    }
    class LectorEnVoz {
        +leer(markdown, idioma, alEmpezar)
        +reproducir(clip)
        +detener()
        +nivel() Float
    }
    class VoiceService {
        +config() VoiceConfig
        +speechToText() SpeechToTextGateway?
        +textToSpeech() TextToSpeechGateway?
        +sherpaTts(vozId, hablante) SherpaTextToSpeech
        +problems() List~String~
    }
    class WhisperManager
    class SherpaManager
    class AudioClip
    class VoiceException {
        +code: VoiceErrorCode
    }

    SpeechToTextGateway <|-- OpenAiSpeechToText
    SpeechToTextGateway <|-- WhisperCliSpeechToText
    TextToSpeechGateway <|-- OpenAiTextToSpeech
    TextToSpeechGateway <|-- SystemTextToSpeech
    TextToSpeechGateway <|-- SherpaTextToSpeech
    MicrophoneCapture <|-- JdkMicrophoneCapture
    AudioLevelSource <|-- JdkMicrophoneCapture
    AudioPlayback <|-- JdkAudioPlayback
    AudioLevelSource <|-- JdkAudioPlayback
    VoiceSession --> MicrophoneCapture
    VoiceSession --> SpeechToTextGateway
    VoiceSession --> AudioPlayback
    VoiceSession ..> SilenceDetector
    VoiceSession ..> AudioResampler
    VoiceSession ..> AudioNormalizer
    VoiceSession ..> ListenResult : devuelve
    LectorEnVoz --> TextToSpeechGateway
    LectorEnVoz --> AudioPlayback
    VoiceService --> WhisperManager
    VoiceService --> SherpaManager
    VoiceService ..> SpeechToTextGateway : crea
    VoiceService ..> TextToSpeechGateway : crea
    WhisperCliSpeechToText ..> WhisperManager
    SherpaTextToSpeech ..> SherpaManager
    SpeechToTextGateway ..> AudioClip
    TextToSpeechGateway ..> AudioClip
    VoiceSession ..> VoiceException
```

## 4. backend: agente y herramientas

```mermaid
classDiagram
    class AgentLoop {
        -gateway: LlmGateway
        -registry: ToolRegistry
        -nativeToolCalls: Boolean
        -toolTimeoutMs: Long
        +maxIterations: Int
        +run(messages, ctx, onEvent) AgentAnswer
    }
    class AgentEvent {
        <<sealed>>
        Text
        ToolStart
        ToolEnd
    }
    class AgentAnswer {
        <<data>>
        +text: String
        +toolCalls: List~ExecutedTool~
    }
    class PromptToolParser {
        +feed(delta) String
        +flush() String
        +drain() List~String~
    }
    class ToolCallSanitizer {
        <<object>>
        +block(raw) SanitizedToolCall
        +args(name, argsJson) SanitizedToolCall
    }
    class SanitizedToolCall {
        <<sealed>>
        Valid
        Invalid
    }
    class ToolRegistry {
        +all() List~Tool~
        +specs() List~ToolSpec~
        +byName(name) Tool?
        +addAll(tools)
        +replaceOrigin(origin, tools)
        +parseArgs(argsJson) JsonObject
    }
    class Tool {
        <<interface>>
        +spec: ToolSpec
        +category: ToolCategory
        +origin: ToolOrigin
        +describeCall(args) String
        +execute(args, ctx) ToolResult
    }
    class ToolPermissions {
        <<object>>
        +authorize(tool, argsJson, ctx) PermissionDecision
    }
    class ToolContext {
        <<data>>
        +chatId: String
        +outputsDir: Path
        +grantedCategories: Set~ToolCategory~
        +requestPermission: suspend (PermissionRequest) -> PermissionDecision
    }
    class ToolResult {
        <<sealed>>
        Ok(text, artifacts)
        Error(message)
        +render() String
    }
    class ToolCategory {
        <<enum>>
        NONE
        FILES
        WEB
        MCP
    }
    class PermissionDecision {
        <<enum>>
        ALLOW_ONCE
        ALLOW_ALWAYS
        DENY
    }
    class GetTimeTool
    class CreateFileTool
    class DownloadUrlTool
    class LatexCompileTool
    class WebSearchTool
    class WebFetchTool
    class SearchProvider {
        <<interface>>
    }
    class DuckDuckGoProvider
    class WikipediaProvider
    class ChainSearchProvider

    AgentLoop --> ToolRegistry
    AgentLoop ..> PromptToolParser : modo por prompt
    AgentLoop ..> ToolCallSanitizer
    AgentLoop ..> ToolPermissions
    AgentLoop ..> AgentEvent : emite
    AgentLoop ..> AgentAnswer : devuelve
    ToolCallSanitizer ..> SanitizedToolCall
    ToolRegistry o-- Tool
    Tool ..> ToolContext
    Tool ..> ToolResult
    Tool --> ToolCategory
    ToolPermissions ..> PermissionDecision
    Tool <|-- GetTimeTool
    Tool <|-- CreateFileTool
    Tool <|-- DownloadUrlTool
    Tool <|-- LatexCompileTool
    Tool <|-- WebSearchTool
    Tool <|-- WebFetchTool
    WebSearchTool --> SearchProvider
    SearchProvider <|-- DuckDuckGoProvider
    SearchProvider <|-- WikipediaProvider
    SearchProvider <|-- ChainSearchProvider
    ChainSearchProvider o-- SearchProvider
```

## 5. backend: MCP

```mermaid
classDiagram
    class McpManager {
        +tools() List~Tool~
        +statuses() List~McpServerStatus~
        +refresh() List~Tool~
        +close()
    }
    class McpConnector {
        <<interface>>
        +connect(server) McpConnection
    }
    class DefaultMcpConnector
    class McpStdioConnector
    class PendingMcpConnector { <<object>> }
    class McpConnection {
        <<interface>>
        +serverId: String
        +displayName: String
        +listTools() List~McpToolDescriptor~
        +callTool(name, args) McpToolResult
    }
    class StdioMcpConnection {
        +start()
        +initialize()
    }
    class McpProcess {
        <<interface>>
        +write(line)
        +readLine() String?
        +terminate()
        +stderrTail() String
    }
    class McpProtocol {
        <<object>>
        +request(id, method, params) JsonObject
        +notification(method, params) JsonObject
        +parse(line) JsonObject?
    }
    class McpToolAdapter {
        +qualifiedName: String
    }
    class Tool { <<interface>> }
    class McpServerConfig {
        <<data>>
        +problems() List~String~
    }
    class McpServerStatus { <<data>> }

    McpConnector <|-- DefaultMcpConnector
    McpConnector <|-- McpStdioConnector
    McpConnector <|-- PendingMcpConnector
    McpConnection <|-- StdioMcpConnection
    Tool <|-- McpToolAdapter
    McpManager --> McpConnector
    McpManager o-- McpToolAdapter
    McpManager ..> McpServerConfig
    McpManager ..> McpServerStatus
    McpToolAdapter --> McpConnection
    McpStdioConnector ..> StdioMcpConnection : crea
    StdioMcpConnection --> McpProcess
    StdioMcpConnection ..> McpProtocol
```

## 6. backend: RAG y persistencia

```mermaid
classDiagram
    class RagEngine {
        -cfg: RagConfig
        -kb: KnowledgeBase
        -llm: LlmGateway
        +prepare(question, history, useDocs) Prepared
        +ask(question, history) Answer
        +askGeneral(question, history) Answer
        +verify(answer, sources) CitationReport
    }
    class Prepared {
        <<data>>
        +sources: List~Chunk~
        +messages: List~ChatMessage~
    }
    class KnowledgeBase {
        +motorDocsDir: Path
        +chunkCount: Int
        +sync(onStatus)
        +retrieve(query, k, idioma) List~Chunk~
        +idiomas() Set~String~
    }
    class GithubDocsSource {
        +load() List~Doc~
    }
    class LocalDocsSource {
        +load() List~Doc~
    }
    class Chunker {
        <<object>>
        +split(doc, size, overlap) List~Chunk~
    }
    class Bm25Index {
        +search(query, k, idioma) List~Pair~
        +idiomas() Set~String~
    }
    class Doc {
        <<data>>
        +source: String
        +path: String
        +text: String
    }
    class Chunk {
        <<data>>
        +source: String
        +path: String
        +heading: String
        +text: String
        +idioma: String
    }
    class CitationVerifier {
        <<object>>
        +citedIndexes(answer) List~Int~
        +verify(answer, sources) CitationReport
    }
    class CitationReport {
        <<data>>
        +checks: List~CitationCheck~
        +hasCitations: Boolean
        +valid: Boolean
    }
    class CitationCheck {
        <<data>>
        +index: Int
        +snippet: String
        +supported: Boolean
        +reason: String
    }
    class ChatStore {
        <<object>>
        +load(path) List~StoredNode~
        +save(nodes, path)
    }
    class StoredNode {
        <<data>>
        +id: String
        +folder: Boolean
        +name: String
        +messages: List~StoredMessage~
        +children: List~StoredNode~
        +grantedCats: List~String~
    }
    class StoredMessage { <<data>> }
    class AppConfig {
        <<data>>
        +llm: LlmConfig
        +rag: RagConfig
        +tools
        +mcp: McpConfig
        +voice: VoiceConfig
        +loadOrCreate()$ AppConfig
    }

    RagEngine --> KnowledgeBase
    RagEngine ..> CitationVerifier
    RagEngine ..> Prepared : devuelve
    KnowledgeBase ..> GithubDocsSource
    KnowledgeBase ..> LocalDocsSource
    KnowledgeBase ..> Chunker
    KnowledgeBase *-- Bm25Index
    GithubDocsSource ..> Doc : crea
    LocalDocsSource ..> Doc : crea
    Chunker ..> Chunk : crea
    Bm25Index o-- Chunk
    CitationVerifier ..> CitationReport : crea
    CitationReport *-- CitationCheck
    ChatStore ..> StoredNode
    StoredNode *-- StoredMessage
    StoredNode *-- StoredNode : children
```

## 7. uml (biblioteca)

```mermaid
classDiagram
    class UmlDiagram {
        <<sealed interface>>
        +kind: UmlKind
    }
    class ClassDiagram {
        <<data>>
        +clases: List~UmlClass~
        +relaciones: List~UmlRelation~
    }
    class SequenceDiagram { <<data>> }
    class StateDiagram { <<data>> }
    class FlowDiagram { <<data>> }
    class UmlKind {
        <<enum>>
        CLASES
        SECUENCIA
        ESTADOS
        FLUJO
    }
    class UmlClass {
        <<data>>
        +id: String
        +estereotipo: String?
        +atributos: List~String~
        +metodos: List~String~
    }
    class UmlRelation {
        <<data>>
        +origen: String
        +destino: String
        +tipo: RelacionTipo
    }
    class MermaidCodec {
        <<funciones>>
        +parsear(texto) ResultadoMermaid
        +extraerMermaid(texto) String?
        +tipoDeCabecera(linea) UmlKind?
    }
    class ResultadoMermaid {
        <<data>>
        +diagrama: UmlDiagram?
        +tipo: UmlKind?
        +errores: List~Problema~
        +avisos: List~Problema~
        +valido: Boolean
    }
    class PlantUml {
        <<funciones>>
        +convertirPlantUml(texto) Result~String~
    }
    class Layout {
        <<funciones>>
        +construirEscena(diagrama) Escena
    }
    class Escena {
        <<data>>
        +ancho: Float
        +alto: Float
        +elementos: List~ElementoEscena~
    }
    class ElementoEscena {
        <<sealed interface>>
    }
    class Caja { <<data>> }
    class Linea { <<data>> }
    class Texto { <<data>> }
    class Marco { <<data>> }
    class Nota { <<data>> }
    class LineaVida { <<data>> }
    class SvgExporter {
        <<object>>
        +exportar(escena) String
    }

    UmlDiagram <|-- ClassDiagram
    UmlDiagram <|-- SequenceDiagram
    UmlDiagram <|-- StateDiagram
    UmlDiagram <|-- FlowDiagram
    UmlDiagram --> UmlKind
    ClassDiagram *-- UmlClass
    ClassDiagram *-- UmlRelation
    MermaidCodec ..> ResultadoMermaid : crea
    ResultadoMermaid --> UmlDiagram
    PlantUml ..> MermaidCodec : produce texto para
    Layout ..> UmlDiagram
    Layout ..> Escena : crea
    Escena *-- ElementoEscena
    ElementoEscena <|-- Caja
    ElementoEscena <|-- Linea
    ElementoEscena <|-- Texto
    ElementoEscena <|-- Marco
    ElementoEscena <|-- Nota
    ElementoEscena <|-- LineaVida
    SvgExporter ..> Escena
```

## 8. frontend: estado del chat

```mermaid
classDiagram
    class ChatViewModel {
        +scope: CoroutineScope
        +config: AppConfig
        +screen: Screen
        +messages: List~UiMessage~
        +activeChatId: String
        +chatMode: String
        +ready: Boolean
        +busy: Boolean
        +vozFase: VozFase
        +send(text, imagenes)
        +cancel()
        +regenerate(index)
    }
    class ChatEngine {
        <<funciones>>
        +boot()
        +restartGateway()
        +processPendingMessages()
        +reindex()
    }
    class ChatVoice {
        <<funciones>>
        +toggleDictation()
        +startVoiceChat()
        +startVoiceMode()
        +comenzarConversacion()
        +interrumpirVoz()
        +stopVoiceMode()
    }
    class ChatTools {
        <<funciones>>
        +refreshMcpTools()
    }
    class ChatPermissions {
        <<funciones>>
        +answerPermission(decision)
        +grantCategory(chatId, categoria)
    }
    class ChatTree
    class UiMessage {
        <<data>>
        +role: String
        +text: String
        +sources: List~String~
        +toolCalls: List~UiToolCall~
        +attachments: List~UiAttachment~
        +citation: UiCitation?
        +images: List~String~
    }
    class Screen {
        <<enum>>
        LOADING
        CHAT
        VOICE
        UML
        ASSETS
        MODELS
        APIS
        MCP
        SETTINGS
    }
    class VozFase {
        <<enum>>
        INACTIVA
        LISTO
        ESCUCHANDO
        PENSANDO
        HABLANDO
        ERROR
    }

    ChatEngine ..> ChatViewModel : extiende
    ChatVoice ..> ChatViewModel : extiende
    ChatTools ..> ChatViewModel : extiende
    ChatPermissions ..> ChatViewModel : extiende
    ChatViewModel *-- ChatTree
    ChatViewModel *-- UiMessage
    ChatViewModel --> Screen
    ChatViewModel --> VozFase
    ChatViewModel --> LlmService
    ChatViewModel --> ModelManager
    ChatViewModel --> KnowledgeBase
    ChatViewModel --> RagEngine
    ChatViewModel --> ToolRegistry
    ChatViewModel --> McpManager
    ChatViewModel --> VoiceService
```

## 9. frontend: Diagramas UML

```mermaid
classDiagram
    class UmlState {
        +documentos: List~DocumentoUml~
        +activaId: String?
        +activo: DocumentoUml?
        +adjuntos: List~ArchivoContexto~
        +panelCarpeta: PanelCarpeta?
        +cerrando: DocumentoUml?
        +aviso: String
        +iniciar()
        +nuevo(kind)
        +abrir()
        +guardar()
        +pedirCerrar(id)
        +generar()
        +corregir()
        +agregarContexto()
        +abrirPanelCarpeta(grupo, todoMarcado)
        +aplicarPanelCarpeta()
        +descargar(formato)
    }
    class DocumentoUml {
        +id: String
        +codigo: String
        +nombre: String
        +ruta: Path?
        +editado: Boolean
        +resultado: ResultadoMermaid
        +escena: Escena
        +zoom: Float
        +editar(texto, ahoraMs, forzar)
        +deshacer() Boolean
        +rehacer() Boolean
        +guardada() PestaniaGuardada
    }
    class PilaDeshacer {
        +puedeDeshacer: Boolean
        +puedeRehacer: Boolean
        +registrar(previo, nuevo, ahoraMs, forzar)
        +deshacer(actual) String?
        +rehacer(actual) String?
    }
    class PanelCarpeta {
        +grupo: String
        +raiz: Path
        +candidatos: List~Candidato~
        +marcados: Set~String~
        +dir: String
        +uso: UsoContexto
        +entra: Boolean
        +alternar(entrada)
        +alternarActual()
        +truncar()
        +subir()
    }
    class UmlSeleccionCarpeta {
        <<funciones>>
        +entradasDe(candidatos, dir, marcados) List~EntradaCarpeta~
        +alternarCarpeta(candidatos, dir, marcados) Set~String~
        +usoDe(candidatos, marcados) UsoContexto
        +entraEnCupo(uso, cupoArchivos, cupoBytes) Boolean
        +truncarSeleccion(...) Set~String~
    }
    class UmlContexto {
        <<funciones>>
        +recorrerCarpeta(raiz, extensiones) List~Candidato~
        +elegirDeCarpeta(candidatos, maxArchivos, maxBytes) Pair
    }
    class ArchivoContexto {
        <<data>>
        +nombre: String
        +contenido: String
        +grupo: String
    }
    class Candidato {
        <<data>>
        +ruta: Path
        +relativa: String
        +bytes: Long
    }
    class PestaniaGuardada { <<data>> }
    class VersionUml { <<data>> }

    UmlState --> ChatViewModel
    UmlState *-- DocumentoUml
    UmlState o-- ArchivoContexto
    UmlState --> PanelCarpeta
    UmlState ..> UmlContexto
    UmlState ..> VersionUml : historial
    DocumentoUml *-- PilaDeshacer
    DocumentoUml ..> PestaniaGuardada : sesión
    DocumentoUml ..> MermaidCodec
    DocumentoUml ..> Layout
    PanelCarpeta o-- Candidato
    PanelCarpeta ..> UmlSeleccionCarpeta
    UmlContexto ..> Candidato : crea
```
