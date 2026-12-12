package rag.engine

import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import llm.api.LlmGateway
import llm.config.ChatMessage
import rag.config.AppPaths
import rag.config.RagConfig
import rag.idioma.Idioma
import rag.retrieval.Bm25Index
import rag.retrieval.Chunk
import rag.retrieval.KnowledgeBase

class Answer(val sources: List<Chunk>, val tokens: Flow<String>)

/** Mensajes ya armados para una pregunta, con las fuentes de contexto. */
data class Prepared(val sources: List<Chunk>, val messages: List<ChatMessage>)

class RagEngine(
    private val cfg: RagConfig,
    private val kb: KnowledgeBase,
    private val llm: LlmGateway,
    /**
     * Capa de perfil (quién es el asistente, `rag.perfil.Perfil`): va antes
     * del prompt de cada modo. "" = sin perfil (tests).
     */
    private val perfil: () -> String = { "" },
) {
    /** Prompt de sistema = perfil + instrucciones del modo + idioma de la conversación. */
    private fun sistema(modo: String, idioma: String): String =
        listOf(perfil().trim(), modo.trim(), instruccionIdioma(idioma)).filter { it.isNotEmpty() }.joinToString("\n\n---\n\n")

    /** Gateway en uso (por si el caller arma un AgentLoop con el mismo motor). */
    val gateway: LlmGateway get() = llm

    /** Último prompt leído, con la ruta y la fecha de modificación del archivo. */
    @Volatile private var promptLeido: Triple<java.nio.file.Path, java.nio.file.attribute.FileTime, String>? = null

    /**
     * Se puede editar el archivo sin reiniciar la app: se vuelve a leer sólo si
     * cambió su fecha de modificación (antes se leía en cada pregunta).
     */
    private fun systemPrompt(): String {
        val file = AppPaths.resolve(cfg.systemPromptFile)
        val fecha = runCatching { Files.getLastModifiedTime(file) }.getOrNull()
            ?: return "Responde únicamente con la información del CONTEXTO. Si no está, dilo."
        promptLeido?.let { (ruta, cuando, texto) -> if (ruta == file && cuando == fecha) return texto }
        return Files.readString(file).also { promptLeido = Triple(file, fecha, it) }
    }

    /**
     * Arma los mensajes de una pregunta (con o sin RAG). Es lo que el AgentLoop
     * usa como base del bucle; separado de la ejecución para que el loop pueda
     * agregar las rondas de herramientas sin recalcular el contexto.
     */
    fun prepare(question: String, history: List<ChatMessage>, useDocs: Boolean): Prepared {
        val previas = history.filter { it.role == "user" }.map { it.content }
        // Un "ok" o un bloque de código no cambian el idioma de la conversación.
        val idioma = Idioma.deConversacion(question, previas)
        if (!useDocs) {
            return Prepared(
                emptyList(),
                buildList {
                    add(ChatMessage("system", sistema(GENERAL_PROMPT, idioma)))
                    addAll(history.takeLast(cfg.historyTurns * 2))
                    add(ChatMessage("user", question))
                },
            )
        }
        // La pregunta manda; la anterior del usuario sólo aporta tema a un "¿y en C++?".
        // Si la pregunta ya trae tema propio, la anterior pesa menos (no arrastra "Java" a "¿y en C++?").
        val lastUser = previas.lastOrNull().orEmpty()
        val pesoAnterior = if (Bm25Index.tokenize(question).distinct().size >= 3) 0.2 else 0.35
        val hits = kb.retrieve(listOf(question to 1.0, lastUser to pesoAnterior), cfg.topK, idioma)

        val context = if (hits.isEmpty()) "(sin resultados en la documentación)" else
            hits.mapIndexed { i, c -> "[${i + 1}] (${c.label} — ${c.seccion})\n${c.text}" }
                .joinToString("\n\n---\n\n")

        val messages = buildList {
            add(ChatMessage("system", sistema(systemPrompt(), idioma)))
            addAll(history.takeLast(cfg.historyTurns * 2))
            add(ChatMessage("user", "CONTEXTO:\n$context\n\nPREGUNTA:\n$question"))
        }
        return Prepared(hits, messages)
    }

    /** Modo Docs: responde del contexto con citas (streaming de texto puro). */
    fun ask(question: String, history: List<ChatMessage>): Answer {
        val p = prepare(question, history, useDocs = true)
        return Answer(p.sources, llm.chatText(p.messages))
    }

    /**
     * Verifica las citas de una respuesta contra sus fuentes (F9).
     *
     * Determinista: no llama al modelo ni a la red. El verificador abre cada
     * fuente citada y comprueba que el fragmento esté respaldado por ella.
     */
    fun verify(answer: String, sources: List<Chunk>): CitationReport =
        CitationVerifier.verify(answer, sources)

    /**
     * Modo General: conversación libre SIN la restricción de responder sólo de
     * la documentación. El modelo usa su propio conocimiento; no hay fuentes
     * que citar. Es lo que permite charlar cuando la base está vacía.
     */
    fun askGeneral(question: String, history: List<ChatMessage>): Answer {
        val p = prepare(question, history, useDocs = false)
        return Answer(emptyList(), llm.chatText(p.messages))
    }

    companion object {
        /** Prompt del modo General (chatear sin depender de la documentación). */
        /**
         * Idioma fijo de la respuesta: el de la conversación, aunque la
         * documentación del contexto esté en otro idioma.
         */
        internal fun instruccionIdioma(idioma: String): String {
            val nombre = Idioma.nombre(idioma)
            return "Idioma de esta conversación: $nombre ($idioma). Respondé siempre en $nombre, aunque el " +
                "CONTEXTO o la documentación estén en otro idioma (traducí lo que cites). Cambiá de idioma sólo " +
                "si el usuario escribe en otro idioma o te lo pide. No mezcles idiomas en una misma respuesta; " +
                "el código y sus identificadores quedan como están."
        }

        /** Modo General: sólo cómo responder (quién es lo dice el perfil). */
        private val GENERAL_PROMPT = """
            Modo General: conversación libre, sin documentación adjunta.
            Respondé en el idioma de la pregunta, de forma clara y concisa.
            Si mostrás código, usá bloques de código. No inventes fuentes ni citas.
        """.trimIndent()
    }
}
