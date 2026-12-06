package voice.sherpa

/**
 * Catálogo de voces neuronales para sherpa-onnx (P5), todas de la release
 * `tts-models` de `k2-fsa/sherpa-onnx`.
 *
 * - **Kokoro multilingüe** (v1.0): un modelo, 54 voces; tres nativas en español
 *   (Dora, Alex, Santa). La versión int8 es la recomendada (132 MB).
 * - **Piper en español** (VITS): una voz por modelo, livianas. Cada una en
 *   int8 (chica) y en precisión completa (mejor calidad).
 *
 * Es puro (sin red ni disco): los tamaños son los publicados en la release.
 */
object CatalogoVoces {

    const val REPO = "k2-fsa/sherpa-onnx"
    const val TAG = "tts-models"

    /** Voz por defecto (decidido 2026-12-03): Kokoro int8 con Dora en español. */
    const val POR_DEFECTO = "kokoro-int8-multi-lang-v1_0"

    /** URL de descarga de una voz. */
    fun url(voz: VozSherpa): String = "https://github.com/$REPO/releases/download/$TAG/${voz.archivo}"

    val VOCES: List<VozSherpa> by lazy { buildList {
        add(
            VozSherpa(
                id = "kokoro-int8-multi-lang-v1_0", etiqueta = "Kokoro multilingüe (int8)", tipo = TipoVoz.KOKORO,
                idioma = "multi", calidad = "alta", sizeMb = 132,
                descripcion = "54 voces en 9 idiomas, 3 en español. La más natural; recomendada.",
                hablantes = KOKORO_HABLANTES,
            ),
        )
        add(
            VozSherpa(
                id = "kokoro-multi-lang-v1_0", etiqueta = "Kokoro multilingüe (completa)", tipo = TipoVoz.KOKORO,
                idioma = "multi", calidad = "alta", sizeMb = 350,
                descripcion = "Las mismas voces en precisión completa: en algunas CPU es más rápida que la int8.",
                hablantes = KOKORO_HABLANTES,
            ),
        )
        for ((nombre, info) in PIPER_ES) {
            val (etiqueta, completa, int8, hablantes) = info
            val calidad = when (nombre.substringAfterLast('-')) { "high" -> "alta"; "medium" -> "media"; else -> "baja" }
            add(
                VozSherpa(
                    id = "vits-piper-$nombre-int8", etiqueta = "$etiqueta (int8)", tipo = TipoVoz.VITS,
                    idioma = nombre.substringBefore('-'), calidad = calidad, sizeMb = int8,
                    descripcion = "Piper, ${nombre.substringBefore('-')}. Liviana y rápida.", hablantes = hablantes,
                ),
            )
            add(
                VozSherpa(
                    id = "vits-piper-$nombre", etiqueta = "$etiqueta (completa)", tipo = TipoVoz.VITS,
                    idioma = nombre.substringBefore('-'), calidad = calidad, sizeMb = completa,
                    descripcion = "Piper, ${nombre.substringBefore('-')}. Precisión completa.", hablantes = hablantes,
                ),
            )
        }
    } }

    fun porId(id: String): VozSherpa? = VOCES.firstOrNull { it.id == id }

    /** Hablante por defecto de una voz: la primera voz en español, o la 0. */
    fun hablantePorDefecto(voz: VozSherpa): Int =
        voz.hablantes.firstOrNull { it.idioma == "es" }?.sid ?: voz.hablantes.firstOrNull()?.sid ?: 0

    private data class InfoPiper(val etiqueta: String, val completaMb: Int, val int8Mb: Int, val hablantes: List<HablanteVoz>)

    private fun una(nombre: String, genero: String) = listOf(HablanteVoz(0, nombre, "es", genero))

    /** Voces Piper en español convertidas por sherpa-onnx (tamaños de la release). */
    private val PIPER_ES: List<Pair<String, InfoPiper>> by lazy { listOf(
        "es_AR-daniela-high" to InfoPiper("Daniela · Argentina", 116, 35, una("Daniela", "mujer")),
        "es_MX-claude-high" to InfoPiper("Claude · México", 67, 21, una("Claude", "mujer")),
        "es_MX-ald-medium" to InfoPiper("Ald · México", 67, 21, una("Ald", "hombre")),
        "es_ES-davefx-medium" to InfoPiper("Davefx · España", 67, 21, una("Davefx", "hombre")),
        "es_ES-sharvard-medium" to InfoPiper(
            "Sharvard · España", 80, 24,
            listOf(HablanteVoz(0, "Sharvard (hombre)", "es", "hombre"), HablanteVoz(1, "Sharvard (mujer)", "es", "mujer")),
        ),
        "es_ES-miro-high" to InfoPiper("Miro · España", 67, 21, una("Miro", "hombre")),
        "es_ES-carlfm-x_low" to InfoPiper("Carlfm · España (muy liviana)", 27, 13, una("Carlfm", "hombre")),
    ) }

    /** Idioma (para `--kokoro-lang`) según la primera letra del nombre de la voz de Kokoro. */
    private val IDIOMA_KOKORO = mapOf(
        'a' to "en-us", 'b' to "en-gb", 'e' to "es", 'f' to "fr-fr", 'h' to "hi",
        'i' to "it", 'j' to "ja", 'p' to "pt-br", 'z' to "cmn",
    )

    /** Las 54 voces de Kokoro v1.0 en el orden de `voices.bin` (sid = posición). */
    private val NOMBRES_KOKORO = (
        "af_alloy,af_aoede,af_bella,af_heart,af_jessica,af_kore,af_nicole,af_nova,af_river,af_sarah,af_sky," +
            "am_adam,am_echo,am_eric,am_fenrir,am_liam,am_michael,am_onyx,am_puck,am_santa,bf_alice,bf_emma," +
            "bf_isabella,bf_lily,bm_daniel,bm_fable,bm_george,bm_lewis,ef_dora,em_alex,ff_siwis,hf_alpha,hf_beta," +
            "hm_omega,hm_psi,if_sara,im_nicola,jf_alpha,jf_gongitsune,jf_nezumi,jf_tebukuro,jm_kumo,pf_dora,pm_alex," +
            "pm_santa,zf_xiaobei,zf_xiaoni,zf_xiaoxiao,zf_xiaoyi,zm_yunjian,zm_yunxi,zm_yunxia,zm_yunyang,em_santa"
        ).split(',')

    /** Hablantes de Kokoro, los de español primero. */
    val KOKORO_HABLANTES: List<HablanteVoz> by lazy { NOMBRES_KOKORO.mapIndexed { sid, n ->
        HablanteVoz(
            sid = sid,
            nombre = n.substringAfter('_').replaceFirstChar { it.uppercase() },
            idioma = IDIOMA_KOKORO[n[0]] ?: "en-us",
            genero = if (n[1] == 'f') "mujer" else "hombre",
        )
    }.sortedBy { if (it.idioma == "es") 0 else 1 } }
}

enum class TipoVoz { KOKORO, VITS }

/** Un hablante dentro de un modelo de voz (`--sid`). */
data class HablanteVoz(val sid: Int, val nombre: String, val idioma: String, val genero: String)

/** Un modelo de voz descargable. */
data class VozSherpa(
    /** Nombre del paquete en la release (y de su carpeta al extraerlo). */
    val id: String,
    val etiqueta: String,
    val tipo: TipoVoz,
    /** "multi" o la variante regional (`es_AR`). */
    val idioma: String,
    val calidad: String,
    val sizeMb: Int,
    val descripcion: String,
    val hablantes: List<HablanteVoz>,
) {
    val archivo: String get() = "$id.tar.bz2"
}
