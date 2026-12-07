# Registro de Cambios - FunshiEngineAI

## v0.27.3 (2026-12-07) — UML: abrir carpetas

### ✨ Nuevas Características
- **Abrir acepta carpetas**: cada diagrama de adentro (subcarpetas incluidas) se abre en su
  pestaña. Se usan las mismas exclusiones que el contexto (`.git`, `build`, `node_modules`,
  `.gitignore`…); los `.mmd`/`.puml` van primero y los `.md`/`.txt` sólo se abren si tienen un
  diagrama, el resto se saltea en silencio. Hasta 30 pestañas nuevas por vez; el aviso dice
  cuántos se abrieron, se saltearon o quedaron afuera.
- Los selectores de Abrir y Contexto tienen un botón **"Usar esta carpeta"**: en Swing, una
  carpeta con doble clic se abre en lugar de elegirse. Escribir la ruta de la carpeta y Enter
  también la elige.

### 🔎 Verificado
- En runtime: una carpeta con `clases.mmd`, `sub/motor.puml`, `docs/secuencia.md`, un README sin
  diagrama y `build/` abrió 3 pestañas y salteó el README.
- 675 tests verdes.

## v0.27.2 (2026-12-07) — UML: cerrar todas las pestañas

### 🐛 Correcciones
- **Diagramas UML**: se pueden cerrar todas las pestañas. Antes, al cerrar la última (incluso
  con "Cerrar sin guardar") aparecía otra con la plantilla. Ahora queda un aviso "No hay
  diagramas abiertos" con "Nuevo diagrama de clases" y "Abrir"; Guardar, Descargar y Corregir
  se desactivan, y "Generar" abre lo que devuelve la IA en una pestaña nueva. Una sesión sin
  pestañas también se recuerda al reiniciar.

### 🎨 Interfaz
- Las cabeceras de **Modo voz** y **Diagramas UML** ya no muestran la descripción debajo del
  título. El ícono de Modo voz usa el color primario, como el de UML. La cabecera de UML tiene
  alto fijo, así los chips de tipo y "Sin guardar" no mueven la pantalla.

### 🔎 Verificado
- 671 tests verdes.
- En runtime: editar la única pestaña, cerrarla con × y "Cerrar sin guardar" deja la pantalla
  vacía y `sesion.txt` sin pestañas.

## v0.27.1 (2026-12-07) — UML: deshacer y rehacer

### ✨ Nuevas Características
- **Ctrl+Z / Ctrl+Y** (también Ctrl+Shift+Z) en el editor Mermaid, más dos botones en su
  cabecera. Cada pestaña tiene su propio historial (hasta 200 pasos) y los reemplazos de la IA
  también se deshacen.
- La escritura se agrupa como en un editor de código: una palabra es un paso; un salto de línea
  con su indentación se suma a la palabra que sigue; pegar o una pausa de más de un segundo
  abren un paso nuevo. Al deshacer, el cursor queda donde estaba el cambio.

### 🔎 Verificado
- En runtime: escribir "class Moto" y deshacer con el botón quita la palabra y habilita rehacer.
- 670 tests verdes.

## v0.27.0 (2026-12-07) — UML: pestañas y carpetas como contexto

### ✨ Nuevas Características
- **Pestañas de archivos abiertos**: "Abrir" acepta varios archivos y cada uno queda en su
  pestaña, encima del editor. Un archivo ya abierto sólo se activa. "Nuevo", "Abrir en pestaña"
  del historial y los diagramas que llegan del chat abren una pestaña nueva en lugar de pisar la
  activa. Cada pestaña conserva su zoom; un punto marca los cambios sin guardar y el tooltip
  muestra la ruta.
- **Guardar directo + Guardar como**: "Guardar" (Ctrl+S) escribe en el archivo de la pestaña;
  si nunca se guardó, o si vino de PlantUML/Markdown (que no se reescriben), pregunta dónde.
  "Guardar como" (Ctrl+Shift+S) siempre pregunta y arranca en la carpeta del archivo.
- **Cerrar pestañas**: × o Ctrl+W; con cambios sin guardar pregunta Guardar / Cerrar sin
  guardar / Cancelar, y lo descartado queda en el historial. Ctrl+Tab y Ctrl+Shift+Tab cambian
  de pestaña.
- **Sesión**: las pestañas, su orden, la activa y el texto sin guardar se restauran al volver a
  abrir la app (`app-home/uml/sesion/`). El `borrador.mmd` de la versión anterior se migra a la
  primera pestaña.
- **Carpetas como contexto**: "Contexto" acepta archivos y carpetas. Una carpeta se recorre
  entera (8 niveles, sin enlaces), filtra por extensión, salta `build`, `node_modules`, `.git` y
  similares y respeta los patrones simples de su `.gitignore`. Es un solo chip
  ("src/ · 14 archivos") y el prompt lleva rutas relativas.

### 🔧 Cambios
- Topes del contexto: 40 archivos / 32 KB por archivo / 128 KB en total. Si no entra todo se
  priorizan diagramas y archivos chicos y se avisa cuántos quedaron afuera; con el modelo local
  (8192 tokens) se avisa cuando el contexto pasa de ~20 KB.
- Los selectores de archivos de UML muestran carpetas ocultas (`.local`, `.config`).
- `UmlState` maneja una lista de `DocumentoUml`; la persistencia de pestañas vive en
  `UmlSesion.kt` (texto plano, escritura atómica del índice).

### 🔎 Verificado
- En runtime: el borrador anterior se recuperó como pestaña; se abrieron dos `.mmd` de una
  carpeta oculta en dos pestañas; Ctrl+S escribió en el archivo de origen; el punto de "sin
  guardar" aparece al editar; una carpeta adjuntó 4 archivos salteando `build/`; la sesión quedó
  en disco con las 3 pestañas y la activa.
- 660 tests verdes.

## v0.26.3 (2026-12-06) — UML: vista previa navegable

### ✨ Nuevas Características
- **Arrastrar para navegar**: con la vista en un zoom fijo se puede mover el diagrama
  arrastrando con el mouse. El desplazamiento se conserva entre cambios de zoom y se limita
  para que la escena no salga por completo de la vista.
- **Rueda del mouse para zoom**: la rueda acerca y aleja sobre la vista (también desde
  "Ajustada", tomando la escala vigente como punto de partida), dentro del rango 20 %–400 %.
- La línea de resumen bajo la vista previa indica el gesto disponible ("rueda del mouse para
  acercar" o "arrastrá para mover").

### 🔧 Cambios
- `EscenaCanvas` acepta `arrastrable` y `onZoom`; la exportación PNG los deja apagados.
- `UmlState.fijarZoom` centraliza el zoom absoluto pedido desde la rueda.
- Nuevo test del diagrama de 19 estados / 37 transiciones: exige el final al pie, etiquetas sin
  superposición y ninguna arista atravesando cajas.

### 🔎 Verificado
- En runtime: el diagrama de 37 transiciones se explora con rueda (80 %), se arrastra hacia el
  sector derecho y "Ajustar" vuelve a encuadrarlo completo.
- 641 tests verdes.

## v0.26.2 (2026-12-06) — UML: aristas que no cruzan estados y canales repartidos

### 🔧 Cambios
- **Aristas sin atravesar cajas**: las vueltas salen por abajo del origen (en el hueco bajo su
  fila), corren por un canal y entran por arriba del destino (en el hueco sobre su fila). Las
  aristas largas también entran por arriba y su canal queda a la derecha de todas las cajas.
- **Canales a ambos lados**: el lado se elige según la posición del destino respecto del centro
  del diagrama; si está centrado se alternan izquierda/derecha para repartir el dibujo. Los
  canales de las aristas largas tienen su propia franja junto al borde derecho.
- **Pintado en dos pasadas**: primero cajas y aristas, después todos los textos con su chip.
  Ninguna arista puede quedar dibujada sobre una etiqueta.
- **Escena normalizada**: si los canales de la izquierda dan coordenadas negativas, la escena
  se corre para que nada quede fuera del lienzo.
- 640 tests verdes; el test del diagrama complejo ahora exige que ninguna arista atraviese una
  caja y que haya vueltas por ambos costados.

### 🔎 Verificado
- En runtime: el diagrama de 8 estados / 18 transiciones muestra las etiquetas siempre legibles,
  sin líneas sobre los textos y sin aristas que crucen los estados.

## v0.26.1 (2026-12-06) — UML: diagramas complejos legibles

### 🔧 Cambios
- **Estado final abajo**: `[*]` se ubica siempre en una fila por debajo de todos los estados;
  antes podía compartir fila con estados intermedios y sus flechas cruzaban el centro.
- **Canales de vuelta separados por etiqueta**: la distancia entre canales ahora depende del
  texto más ancho (`pasoCarril`), así "cancelar", "denegado" y "permitido" no se superponen.
- **Etiquetas sin colisiones**: `ZonaEtiquetas` desplaza en vertical las etiquetas que caen
  sobre la misma franja (varias transiciones entre dos filas) y se reserva también para clases
  y flujo.
- **Fondo de etiqueta**: las etiquetas de aristas llevan un chip del color de la caja
  (`Texto.fondo` y `Linea.etiqueta`) en la vista previa y en el SVG; las aristas que pasan por
  detrás ya no cortan el texto.
- Más aire entre filas y columnas (64 px y 96 px).
- 640 tests verdes (nuevo: diagrama de 8 estados y 18 transiciones sin etiquetas superpuestas,
  con el final debajo de todo).

### 🔎 Verificado
- En runtime, el diagrama de 8 estados / 18 transiciones se lee completo: etiquetas legibles con
  su fondo, final al pie y sin textos encimados.

## v0.26.0 (2026-12-06) — Modo voz: inicio explícito, interrupción real y captura

### ✨ Nuevas Características
- **Comenzar explícito**: al entrar a Modo voz se prepara la sesión pero el micrófono no se abre;
  la pantalla queda en **"Listo para comenzar"** y la conversación arranca con el botón
  **Comenzar**.
- **Interrumpir en PENSANDO y HABLANDO**: durante la muletilla o la locución el botón está
  activo, corta el audio y vuelve a escuchar; en PENSANDO además da por vacía la respuesta
  esperada para que el bucle no quede bloqueado. Esc usa el mismo criterio.

### 🔧 Cambios
- **Reproducción interrumpible**: `JdkAudioPlayback.stop()` ahora para, vacía y **cierra** la
  línea, lo que desbloquea `write`/`drain`; el cierre provocado por la interrupción no se
  reporta como error.
- **Síntesis cancelable**: `LectorEnVoz` sintetiza en un scope propio con `Deferred` por frase;
  cancelar la lectura ya no espera al motor nativo (Kokoro podía tardar segundos).
- **Captura**: filtro box antes de decimar de 44,1/48 kHz a 16 kHz (menos aliasing),
  normalización del clip a ~-3 dBFS antes de whisper, piso de ruido adaptativo en
  `SilenceDetector` (umbral efectivo `max(configurado, piso * 3)`, techo 0,06) y endpointing
  del modo voz a 1,1 s de silencio / 350 ms de voz mínima.
- **whisper-cli** corre con los núcleos disponibles (tope 8) para bajar la latencia.
- **Reintentar** tras un error vuelve a preparar la sesión y deja la fase en Listo.
- 639 tests verdes (10 nuevos: normalización, piso de ruido, aliasing, normalización en la
  sesión y cancelación del lector).

### 🔎 Verificado
- En runtime: entrar a Modo voz muestra "Listo para comenzar" con Comenzar; al pulsarlo pasa a
  "Te escucho…" y abre el micrófono; Salir vuelve al chat.
- La interrupción y el desbloqueo de la salida quedan cubiertos por tests (el botón se habilita
  en PENSANDO/HABLANDO y `detener` retorna en menos de 1 s con un TTS que tarda 5 s).

## v0.25.0 (2026-12-06) — UML: render, persistencia, historial y contexto

### ✨ Nuevas Características
- **Borrador persistente** de Diagramas UML: el texto se autoguarda en
  `app-home/uml/borrador.mmd` (debounce de 700 ms) y se recupera al abrir la pantalla, junto
  con el nombre sugerido para descargar.
- **Historial de versiones**: antes de reemplazar el trabajo se archiva la versión anterior en
  `app-home/uml/historial/` (se conservan las últimas 12). El botón **Historial** lista fecha,
  título y tamaño, y **Restaurar** vuelve a esa versión (archivando la actual).
- **Archivos de contexto para la IA**: el botón **Contexto** adjunta código o diagramas
  existentes (máx. 8 archivos, 32 KB cada uno, 128 KB en total) como bloques cercados; se
  muestran como chips quitables y la instrucción pide respetar nombres y convenciones.

### 🔧 Cambios
- **Render de estados y flujo con ciclos**: las aristas de retorno salen por el costado derecho
  y corren por un canal propio, con la etiqueta junto al canal; las capas se calculan sobre el
  DAG sin aristas de retorno, así la cadena se apila en orden.
- **Etiquetas de aristas verticales**: si el tramo medio es vertical, el texto se corre a la
  derecha; ya no queda atravesado por la flecha ("iniciar" en el ciclo de estados).
- **Modo oscuro**: el contenido con padding de `AppShell` usa `Surface(cs.surface)` como color
  por defecto, así los títulos de MCP y Herramientas no se pintan en negro sobre fondo oscuro.
- 629 tests verdes (11 nuevos: persistencia/nombres/poda, contexto/límites/recorte y etiqueta
  de flecha vertical).

### 🔎 Verificado
- En runtime: el borrador vuelve tras reiniciar ("Recuperé el último borrador."), reemplazar
  archiva la versión previa, Historial la restaura y el chip de contexto aparece al adjuntar.
- El ciclo de estados se ve en una columna, con la vuelta por la derecha y "listo" separado de
  "enviar"; "iniciar" queda al costado de su flecha.

## v0.24.0 (2026-12-06) — Aviso de voz lenta persistente

### ✨ Nuevas Características
- **"No volver a mostrar"** en el aviso de Kokoro/Piper del Modo voz: la elección se guarda en
  la config (`voice.tts.avisoKokoroOculto`) y el aviso deja de aparecer entre arranques.
- **Ajustes → Voz** agrega el interruptor "Aviso de voces lentas" para reactivarlo sin editar
  el JSON.

### 🔧 Cambios
- La X del aviso sigue ocultándolo sólo hasta salir de la pantalla; la elección permanente es
  explícita.
- `CURRENT_CONFIG_VERSION` 11 → 12: campo persistido nuevo; la migración v11 → v12 sólo deja
  el default (`false` = aviso visible), sin mover datos.
- 617 tests verdes (1 nuevo: la migración deja el aviso visible).

### 🔎 Verificado
- En runtime: entrar a Modo voz muestra el aviso; "No volver a mostrar" lo quita, salir y
  volver a entrar ya no lo muestra, y `app-config.json` queda con `avisoKokoroOculto: true`.

## v0.23.0 (2026-12-06) — Pantalla MCP

### ✨ Nuevas Características
- **Pantalla MCP** en la barra lateral, entre *Motor y proveedores* y *Ajustes*: resumen de
  conexión (conectados / declarados / herramientas), **Conectar todos** con indicador de
  progreso y el timeout de las peticiones.
- **Una tarjeta por servidor**: estado (conectado, error, deshabilitado), interruptor,
  id/nombre, transporte stdio/http, comando, **argumentos (uno por línea)**, URL, las
  herramientas descubiertas y Guardar/Quitar. Al abrir la pantalla se reconecta sola.
- El estado de los servidores es **reactivo** (`mcpEstados`, `mcpConectando`): el handshake
  corre en `Dispatchers.IO` y los refrescos se serializan con un mutex, así una edición no
  abre dos juegos de conexiones.

### 🔧 Cambios
- **Ajustes → Herramientas** deja un puntero a la pantalla MCP: el editor de servidores no se
  duplica. `/mcp` también apunta ahí.
- `Screen.MCP` + ruta en `AppShell` + destino en la barra lateral.
- Sin bumps de `CURRENT_CONFIG_VERSION`: sólo UI y estado en memoria (el parseo de argumentos
  es puro y tiene tests).
- 616 tests verdes (3 nuevos de argumentos MCP).

### 🔎 Verificado
- En runtime: la entrada MCP aparece arriba de Ajustes; agregar un servidor muestra su tarjeta
  con el problema ("Falta el comando"); guardar con `/bin/false` devuelve el error del handshake
  en la tarjeta ("Stream closed"), y quitarlo limpia la config.

## v0.22.0 (2026-12-06) — Pantalla UML y Assets

### ✨ Nuevas Características
- **Pantalla "Diagramas UML"** en la barra lateral, debajo de Modo voz: editor Mermaid a la
  izquierda y vista previa viva a la derecha, con plantillas de clases, secuencia, estados y
  flujo, zoom (ajustar/±) y el resumen del diagrama (participantes, mensajes, marcos…).
- **Importar y recibir**: Abrir `.mmd`, `.md` (primer bloque `mermaid`) y `.puml`/`.plantuml`
  (conversión best-effort a Mermaid). Los bloques `mermaid` y `plantuml` de las respuestas del
  chat muestran **"Abrir en UML"** y cargan el diagrama en la pantalla.
- **Editar antes de descargar**: el texto se corrige en el editor y la vista previa se actualiza
  al instante; si hay un error, se muestra la línea y el motivo **sin perder la última vista
  válida**. Descargar/Guardar exporta el estado ya editado como `.mmd`, `.md` (bloque mermaid),
  `.svg` y `.png` (2x, fondo claro).
- **Generar y Corregir con IA**: "Generar" crea un diagrama desde una descripción; "Corregir"
  toma el diagrama actual + la instrucción y devuelve un Mermaid completo. Sólo se reemplaza el
  texto si el resultado parsea (saneado + timeout de 120 s), con avisos claros.
- **Assets**: opción debajo de UML con un placeholder estático ("en preparación"); no toca
  config, no persiste nada y no rompe la navegación.

### 🔧 Cambios
- Módulo nuevo `:uml` en Kotlin puro (sin Compose): modelo UML, parser Mermaid tolerante,
  conversión PlantUML, escena, layout y exportador SVG. La misma `Escena` alimenta la vista
  previa, el SVG y el PNG, así que las tres salidas no se desincronizan.
- Layout: clases por herencia, estados/flujo por camino más largo y secuencia por columnas y
  filas. Los marcos (`alt`/`loop`…) dejan aire para su pestaña y las aristas que saltean capas
  bordean por un canal lateral con su etiqueta junto al origen, en vez de cruzar cajas.
- El PNG de compone con `renderComposeScene` + Skia sobre la misma escena (sin WebView ni
  dependencias nuevas).
- Sin bumps de `CURRENT_CONFIG_VERSION`: P10 no agrega campos persistidos.
- 613 tests verdes (14 nuevos: parser por tipo, extracción Markdown, PlantUML, layout y SVG).

### 🔎 Verificado
- **Búsqueda web**: `web_search` (`html.duckduckgo.com`, con reintentos e instant answers +
  Wikipedia de respaldo) y `web_fetch` ya estaban implementados y se probaron contra la red.
  Requieren `tools.enabled` (activo), **permiso WEB por chat** (`/permitir-web` o el diálogo) y
  que el modelo decida llamarlas; en local conviene pedirlo explícitamente ("buscá en
  internet…"). Queda documentado en `.local/analisis/05-uml-y-assets.md`.

## v0.21.7 (2026-12-06) — Títulos inteligentes y búsqueda de chats

### ✨ Nuevas Características
- **Títulos legibles para chats nuevos**: el nombre sale del primer mensaje, limpio de Markdown
  (encabezados, viñetas, citas, backticks), cortado en límite de palabra (≤ 48 caracteres y ≤ 8
  palabras) con `…` sólo si se recortó. El nombre completo se ve en un tooltip.
- **Título por LLM una sola vez**: al terminar la primera respuesta, el modelo propone un título
  de 3 a 6 palabras en el idioma del usuario (20 s de timeout, 2 intentos, errores silenciosos).
  Si falla, queda el heurístico. Renombrar a mano o titular fija `autoName = false` y no se
  vuelve a tocar.
- **Búsqueda tokenizada** (Ctrl+K): todos los términos (AND) sobre nombre, carpetas ancestras y
  mensajes, con prefijo de palabra, ranking y snippets de ±40 caracteres. Los resultados se
  muestran en dos líneas con la coincidencia resaltada y `Enter`/`↑↓`/`Esc` funcionan desde el
  buscador. Sin coincidencias se lee **"Sin resultados para «…»"**.
- Acción **"Regenerar título"** en el menú de la barra lateral y en el ⋮ del chat.

### 🔧 Cambios
- `chats.json` guarda `autoName` por chat; los archivos viejos lo infieren (nombre por defecto =
  automático, nombre propio = manual). No se toca `CURRENT_CONFIG_VERSION`.
- El índice de búsqueda se cachea por chat y se invalida por nombre, carpetas o identidad de la
  lista de mensajes: tipear en un árbol grande no renormaliza todo en cada tecla.
- 599 tests verdes (17 nuevos de títulos, persistencia y búsqueda).

## v0.21.6 (2026-12-06) — Cambio rápido de modelo y redactor más limpio

### ✨ Nuevas Características
- **Botón de modelo en la franja inferior del redactor**: muestra el modelo en uso y abre un menú
  con los **modelos locales ya descargados** y las **APIs guardadas**; un clic cambia de motor sin
  salir del chat (el modelo activo queda marcado y los multimodales llevan la insignia **visión**).
- Sin modelos montados, el botón avisa y lleva directo a **Modelos** para descargar o configurar.
  El pie del menú ofrece siempre "Descargar o configurar modelos…".
- **Imágenes según lo que el modelo puede leer**: con un modelo sin visión, el clip se muestra
  desactivado y el redactor indica **"Imágenes desactivadas"**. Tocar, pegar (Ctrl+V), soltar o
  enviar una imagen explica el motivo y ofrece las salidas (Qwen3-VL local o una API multimodal).
- **Franja inferior punteada** en el redactor: adjuntar, dictado y el selector de modelo viven
  debajo de una línea punteada, separados del texto y del botón enviar, para descomprimir el
  cuadro de escritura.

### 🔧 Cambios
- En modo remoto la visión ya no se da por sentada: se deduce del nombre del modelo
  (`gpt-4o`, `gemini`, `claude-3`, `qwen*-vl`, `llava`, `o3`…) y un modelo de texto bloquea las
  imágenes antes de enviarlas. El `visionApiId` configurado sigue siendo el respaldo.
- Elegir un modelo local desde una API remota ahora **pasa a modo LOCAL** (antes el motor seguía
  usando la API aunque el catálogo marcara el modelo).
- 582 tests verdes (2 nuevos de detección de visión remota).

## v0.21.5 (2026-12-06) — Sugerencias de comandos y arrastre más claro

### ✨ Nuevas Características
- Al escribir **`/…` en el redactor** aparece una **lista acotada de comandos** filtrada por las
  letras tipeadas. Con sólo `/` se sugieren los **5 más usados**; sin historial, los 5 primeros
  alfabéticos. Tras el primer uso, el orden va de más a menos usado.
- **Teclado completo**: `↑↓` mueve la selección, `Tab`/`Enter` completan, `Esc` cierra; con el
  comando exacto escrito, `Enter` lo ejecuta. El clic y el hover también eligen.
- El `/help` ahora **se genera del catálogo** de comandos (una sola fuente de verdad).
- El uso de comandos se persiste en la config (`ui.commandUsage`, esquema **v11**).
- **Arrastre intuitivo del árbol de chats**: el fantasma muestra ícono y nombre siguiendo al
  puntero; la carpeta destino se pinta como receptora y, al soltar sobre un chat, aparece la
  **línea de inserción** exacta. Abajo se explica qué pasará ("anida dentro de…", "ubica justo
  debajo de…") y soltar sobre la propia rama se pinta en **rojo** sin mover nada.
- Mantener 650 ms sobre una carpeta cerrada la **abre sola** para anidar en subcarpetas.

### 🔧 Cambios
- `dropOnto` valida el destino (`puedeSoltarEn`) antes de mover: el modelo y la UI comparten
  la misma regla contra ciclos.
- 580 tests verdes (6 nuevos de sugerencias).

## v0.21.4 (2026-12-06) — Barra lateral y citas más limpias

### 🔧 Cambios
- La **barra lateral expandida ya no muestra el pie con el modelo** ("Listo · local · modelo ·
  visión"): la información del motor ya se ve en el chat. En la barra **colapsada** queda sólo
  el **punto de estado** con su tooltip.
- El **distintivo de citas sólo aparece cuando la respuesta trae citas**: las respuestas sin
  citas ya no muestran "Sin citas".
- Al entrar a **Modo voz, Modelos, Motor y proveedores o Ajustes**, la fila del **chat abierto
  deja de quedar resaltada**: sólo se marca la opción enfocada, sin dos selecciones a la vez.
- 574 tests verdes.

## v0.21.3 (2026-12-06) — Marca en la ventana y animaciones del gatito

### ✨ Nuevas Características
- **Icono de ventana**: la app muestra el gatito minimalista en la barra de tareas y en el
  selector de ventanas (`frontend/src/main/resources/icon.png`: silueta blanca de 12 x 12
  sobre el acento por defecto, cargada con `painterResource`).
- **Al hablar**, el gatito rebota en el lugar (la sombra queda apoyada), la cola sigue el
  ritmo del rebote y dos destellos pixelados titilan a contratiempo; en ánimo triste o error
  los destellos se apagan.
- **Al pensar**, el gato se balancea suave y las burbujas de pensamiento crecen hacia afuera
  y ondulan con fases distintas, en lugar de sólo aparecer y desvanecerse.

### 🔧 Cambios
- La **barra lateral ya no repite logo ni título**: la marca vive en la barra de título de la
  ventana. El botón para ocultarla (Ctrl+B) queda solo, arriba a la derecha.
- Se quitó el **marco de escucha** alrededor del gatito (no aportaba y competía con la
  silueta); el gato, la cola y la sombra quedan centrados en el lienzo.
- La **pantalla de carga** usa los colores del tema (`onSurface`/`onSurfaceVariant`): el texto
  se lee tanto en modo oscuro como claro.
- 574 tests verdes.

## v0.21.2 (2026-12-06) — Retoques del modo voz

### 🔧 Cambios
- El aviso de latencia ("Kokoro tarda ~5 s...") ya no queda fijo en pantalla: se **cierra con
  la ×** o **desaparece solo** al medirse el primer audio del turno. El botón **Cambiar voz**
  sigue disponible mientras se muestra.
- La cabecera del chat ya no muestra el botón **Chat por voz**: el **Modo voz** dedicado es la
  vía para conversar hablando. El comando `/voz` del chat de texto sigue existiendo.

## v0.21.1 (2026-12-06) — Gatito pixel-art en el color acento

### 🔧 Cambios
- El gatito del **Modo voz** pasa de dibujo con curvas y paleta crema/rosa/marrón a
  **pixel-art arcade** en una grilla de **120 x 120** (5 veces más píxeles por lado): la silueta
  son píxeles sólidos y los ojos, la nariz y la boca son huecos que muestran el fondo. Todo el
  gato usa **un solo color: el acento configurado** por el usuario.
- Ojos elípticos por ánimo (arcos felices, entornados, tamaños desparejos al curiosear), orejas
  romas con base fundida en la cabeza y muesca interior, cola pegada al cuerpo que asoma por el
  costado en ambas poses (nunca se esconde), boca kawaii en **ω** cuando está en reposo,
  parpadeo y boca con el nivel real del audio.
- La silueta se dibuja aplanada en tramos por fila con un pequeño solape para que no queden
  líneas de fondo entre filas. Geometría cubierta por `GatitoPixelTest` (574 tests en total).

## v0.21.0 (2026-12-06) — P7: modo voz dedicado con gatito

### ✨ Nuevas Características
- **Modo voz** en la barra lateral: pantalla aparte que **no muestra el chat**. Al entrar
  arranca solo y alterna escuchar (VAD 850 ms) y hablar sin tocar nada más.
- **Gatito kawaii dibujado con Canvas** que respira, parpadea y mueve la cola; la **boca y las
  orejas siguen el nivel real** del micrófono y del altavoz (`AudioLevelSource`), con anillos
  al escuchar y puntos al pensar. Ánimos por reglas con histéresis de 2,5 s (feliz, curiosa,
  pensativa, triste, neutra) según la pregunta y la respuesta.
- **Subtítulos de una línea** (lo entendido y la frase que suena) con toggle, **Interrumpir**
  con botón o Esc (sin salir del modo) y **Salir** que libera micrófono y altavoz. Lo dicho y
  lo respondido queda en el chat activo.
- **Latencia percibida**: si el modelo tarda más de 1,2 s suena una muletilla cacheada; la
  pantalla mide el primer audio de cada turno y avisa cuando la voz es Kokoro (~5 s) ofreciendo
  Piper en Modelos → Voces.

### 🔧 Cambios
- `Screen.VOICE`, `VozFase` y `GatitoAnimo` en `UiState`; bucle `startVoiceMode`/`stopVoiceMode`
  en `ChatVoice` sobre `send()` con TTS obligatorio (fail-fast con guía a Ajustes y Modelos).
  El dictado y el chat por voz de V1 quedan igual; el endpointing de 850 ms se aplica sólo a
  este modo. No cambia `configVersion` ni la configuración guardada.

## v0.20.0 (2026-12-05) — P5: voces neuronales locales (sherpa-onnx)

### ✨ Nuevas Características
- **Locución local con voces neuronales**: sherpa-onnx con **Kokoro multilingüe** (54 voces,
  tres en español: Dora, Alex y Santa) y voces **Piper en español** livianas. Suenan en el
  equipo, sin internet y **sin `espeak-ng`** (que no está en esta máquina y hacía fallar la
  locución local en Linux).
- **Modelos → Voces para leer**: catálogo de voces con tamaño y calidad, **Descargar** (barra
  de progreso, reanudación y verificación SHA-256), **Probar** (lee una frase sin cambiar la
  configuración) y **Usar**. Voz por defecto: Kokoro int8 con una voz en español.
- **Ajustes → Voz → Locución → Local (voces neuronales)**: voz, hablante dentro de Kokoro (los
  de español primero), velocidad e hilos.
- **Botón "Leer en voz alta" en cada respuesta del asistente**: lee por **frases** (la
  siguiente se sintetiza mientras suena la actual, así la primera empieza enseguida) y se corta
  al pedir otra lectura. El texto se limpia antes: sin markdown, sin bloques de código.
- El binario oficial `sherpa-onnx-offline-tts` se gestiona como `llama-server` y `whisper-cli`
  (P1): variante `cpu`, releases **1.x** (las 2.x quitaron espeak-ng y no traen voces en
  español), actualización pendiente al siguiente uso, respaldo y versiones rotas.

### 🔧 Cambios
- `TtsProvider.SHERPA` y campos nuevos en `voice.tts`: `sherpaVoz`, `sherpaHablante` (`--sid`),
  `sherpaHilos`, `sherpaPath` (binario propio) y `sherpaVelocidad`. Las voces se guardan en
  `voice.vocesDir` (`models/voces`). No cambia `configVersion`: los valores por defecto ya
  funcionan.
- La lectura en voz alta del chat por voz usa el mismo lector por frases: ambos caminos
  (`speakAnswers` y el botón por mensaje) comparten `LectorEnVoz`.

## v0.19.1 (2026-12-04) — Respuestas fieles a la documentación, en varios idiomas

### 🐛 Correcciones
- **"Como hago un script en cpp" inventaba la API** (`#include "FunshiEngineGL.h"`,
  `class … : public Script`). Causas en la búsqueda: "C++" se perdía al tokenizar, no
  había raíz común (`script/scripting`), las subsecciones no llevaban el título de su
  sección y las plantillas de código se cortaban a la mitad. Ahora la pregunta trae la
  plantilla real (`IScriptBehaviour`, `REFLECT_*`, `FUNSHI_CREAR_COMPORTAMIENTO`).
- El prompt de Docs prohíbe inventar includes, clases, macros o métodos que no estén en
  el contexto, y responde los seguimientos con el contexto nuevo.
- La documentación indexada estaba vieja (una copia del manual de octubre).

### ✨ Nuevas Características
- **Documentación de FunshiEngine desde GitHub** por defecto: `doc/` y README de
  FunshiEngineOpenGL, FunshiEngineCLI y FunshiEngineAssets (se actualiza al reindexar;
  sin red usa la caché).
- **Multilingüe**: idioma por sufijo (`.en`, `.pt`, `.de`, `.ru`, `.ja`…), búsqueda en
  cualquier alfabeto, una sola versión de cada documento (la del idioma de la pregunta o
  el original) e idioma de respuesta fijo para la conversación. El estado del índice
  muestra los idiomas cargados.
- Búsqueda: bloques de código enteros, ruta de títulos con más peso, `C++` ≠ `.cpp`,
  raíz simple, sinónimos de dominio y la pregunta anterior con menos peso.

### 🔧 Cambios
- Config **v10**: agrega las fuentes de FunshiEngine si no había ninguna y pasa los
  fragmentos de 1200/150 a 1600/200 (si eran los de fábrica).

## v0.19.0 (2026-12-04) — Perfil del asistente: Silvy

### ✨ Nuevas Características
- **Capa de perfil**: el asistente es **Silvy**, asistente de desarrollo del sector de
  Ingeniería y Diseño de FunshiEngine (el motor de videojuegos y su ecosistema). El perfil se
  antepone al prompt de **todos** los modos (General, Docs y voz): sabe su nombre, habla de sí
  en primera persona y no se presenta como un modelo o producto de otra empresa (si insisten,
  dice que funciona sobre un modelo de lenguaje que configura el equipo).
- Vive en `config/perfil.md` (editable, se relee en cada pregunta; `{nombre}` se reemplaza) y
  se gestiona en **Ajustes → Perfil del asistente**: activar/desactivar, nombre, texto y
  "Restaurar el original".
- El chat vacío saluda con el nombre: "Hola, soy Silvy. ¿En qué te ayudo?".

### 🔧 Cambios
- Los prompts de General y de Docs ya no dicen "Eres un asistente…" (lo dice el perfil). El
  `system_prompt.md` de fábrica se reemplaza solo si nunca se editó. En Docs, las preguntas
  sobre el asistente se responden según el perfil y no con "no está en la documentación".

## v0.18.0 (2026-12-04) — P4: imágenes en el chat

### ✨ Nuevas Características
- **Adjuntar imágenes** al mensaje: botón 📎, **arrastrar y soltar** sobre el chat o **Ctrl+V**
  (imagen o archivos copiados). Miniaturas en el redactor con girar y quitar; en el mensaje,
  clic para verla en grande. Hasta 6 por mensaje; se puede enviar sólo la imagen.
- **Modelos locales con visión**: Qwen3-VL 2B/4B/8B (GGUF oficiales de Qwen) con su proyector
  `mmproj`, que se descarga junto al modelo y se pasa a llama-server con `--mmproj`. Al agregar
  un modelo de Hugging Face, si el repo trae `mmproj` se empareja solo (prefiere Q8_0).
- **Remoto**: las imágenes van como partes `image_url` (data URL JPEG) a cualquier API
  compatible con OpenAI, recomprimidas al tope del proveedor (NVIDIA: 130 KB).
- **Motor → Visión**: si el modelo local no ve imágenes, una API guardada puede responder sólo
  los mensajes con imágenes. Si nadie puede verlas, se avisa **antes** de enviar.
- Las imágenes se guardan con el chat (`app-home/chats/<chat>/img/`, ya preparadas: JPEG de
  lado ≤ 1600 px) y se borran con él. El último mensaje con imágenes se reenvía en el
  historial, así se puede seguir preguntando por ella.

### 🔧 Cambios
- Config **v9**: el catálogo guardado recibe los modelos Qwen3-VL (sin tocar los del usuario).
  Nuevos campos `llm.hfMmproj` y `llm.visionApiId`.

### 🐛 Corregido
- Si se creaba o cambiaba de chat mientras la IA respondía (menú contextual), la respuesta se
  perdía y el chat quedaba con la pregunta sola: ahora se guarda en su chat.
- Durante una descarga, el estado del motor decía "Respondiendo".
- En modo local, la barra de estado mostraba el nombre del último modelo remoto usado (o
  "phi-4-mini") en vez del modelo local activo.

## v0.17.0 (2026-12-03) — P3: barra lateral única y tema nuevo

### ✨ Nuevas Características
- **Una sola barra lateral** con la lista de chats y la navegación (Modelos, Motor y
  proveedores, Ajustes): los chats se ven y se abren desde cualquier pantalla. Estado del
  motor abajo ("Listo · local · phi-4-mini").
- **Colapsable** a sólo iconos con tooltips (**Ctrl+B**, se recuerda). **Ctrl+N** chat nuevo,
  **Ctrl+K** buscar chats.
- **Buscador de chats**: por nombre y por contenido, sin distinguir tildes ni mayúsculas;
  encuentra chats dentro de carpetas cerradas.
- Filas con iconos, recorte con "…" y un botón **"…"** al pasar el mouse con el mismo menú
  que el click derecho.
- **Chat**: cabecera con el título (renombrar con el lápiz), modo General/Docs y menú ⋮
  (reindexar, quitar permisos concedidos); mensajes en una columna de lectura centrada;
  respuestas de la IA sin burbuja; acciones como iconos al pasar el mouse; **estado vacío**
  con sugerencias; redactor redondeado con enviar/detener como icono.
- La ventana recuerda tamaño, posición y maximizado; título "FunshiEngineAI"; mínimo 900x600.

### 🎨 Tema
- El esquema completo sale del color de acento: superficies neutras (la barra un tono más
  oscura), el acento sólo en acciones y selección, y se aclara u oscurece solo si no se lee.
  `ThemeTest` comprueba el contraste WCAG de cada par con 8 acentos, en claro y oscuro.

### 🐛 Corregido
- El ítem seleccionado de la barra era violeta sobre violeta (ilegible) y los títulos
  quedaban apagados.
- El menú contextual de un chat se abría lejos de la fila.
- Botón "Borrar" con texto blanco sobre rojo claro.
- **`chats.json` y `app-config.json` se escriben de forma atómica** (temporal + mover): un
  corte a mitad de guardado ya no deja el archivo truncado. `chats.json.bak` guarda el
  estado anterior y se usa si el principal no se puede leer.

## v0.16.0 (2026-12-03) — P2: proveedores y claves de API

### ✨ Nuevas Características
- **Una clave por proveedor** (Google Gemini, OpenAI, NVIDIA NIM, OpenRouter, Groq, xAI y
  servidores propios por host), compartida por todas sus APIs guardadas y por la voz.
- Las claves viven en `config/credentials.json` con permisos **600**, nunca en
  `app-config.json`. Admiten `{env:VAR}` y `{file:ruta}`, y si no hay nada guardado se usa la
  variable estándar del proveedor (`OPENAI_API_KEY`, `GEMINI_API_KEY`…).
- **Motor → API remota → Proveedores**: estado de cada clave **enmascarado** y de dónde sale,
  campo tipo contraseña con "Mostrar", "Probar y ver modelos" (`GET /models`) y clic en un
  modelo para usarlo en el chat (crea o activa su API).
- Ajustes → Voz: el campo de clave se reemplaza por la clave del proveedor de la URL.

### 🔧 Cambios
- Config **v8**: las claves de `llm.apiKey`, `apiPresets[].apiKey` y `voice.stt/tts.apiKey` se
  mueven a `credentials.json` (agrupadas por proveedor) antes de borrarlas de la config.
- El formulario de API ya no muestra la clave guardada: vacío = se conserva.

### 🐛 Corregido
- Sin ninguna API guardada, "API remota" no hacía nada (sólo un error que mandaba a un
  formulario invisible): ahora muestra los proveedores y el alta sin cambiar el motor.

## v0.15.0 (2026-12-03) — P1: binarios oficiales de llama.cpp y whisper.cpp

### ✨ Nuevas Características

#### Ya no se clona ni se compila nada
- `llama-server` y `whisper-cli` se **descargan de las releases oficiales** de
  `ggml-org/llama.cpp` y `ggml-org/whisper.cpp` (módulo nuevo `binarios`).
  Sin git, sin cmake, sin 20 minutos de compilación en el primer arranque.
- **Variante según el equipo**, detectado antes de descargar: GPUs (vulkaninfo,
  lspci), driver NVIDIA, runtime CUDA y ROCm. llama.cpp en Linux elige entre
  `cuda-13`, `cuda-12`, `vulkan`, `rocm` y `cpu`; se puede fijar a mano.
- Descarga **reanudable** y **verificada** (sha256 publicado por GitHub).
- Las librerías se cargan con `LD_LIBRARY_PATH`/`PATH` en el lanzamiento y el
  registro (`bin/<id>/installed.json`) guarda rutas relativas: **mover la carpeta
  del proyecto ya no rompe el motor** (antes fallaba por el RUNPATH del build).

#### Actualizaciones seguras
- Con el motor ya andando se busca una versión nueva y se descarga como
  **pendiente**; se aplica en el **siguiente arranque** y la anterior queda de
  respaldo.
- Si la nueva falla por un problema **propio** (librerías, instrucción ilegal,
  segfault…), se marca **rota**, se vuelve a la anterior y nunca se guarda como
  respaldo ni se reinstala; la próxima versión la reemplaza. Si era la única,
  se baja una **más vieja**.
- Si falla la **variante de GPU** (sin dispositivo Vulkan, driver CUDA viejo),
  se pasa a la siguiente (p. ej. `cpu`) en el mismo arranque.
- Los fallos ajenos a la versión (modelo roto, memoria, puerto, opciones) no la
  tocan, y el banner muestra el **error real** de llama-server.

#### Dónde se ve
- **Motor → Modelo local**: versión en uso, respaldo, pendiente, rotas, equipo
  detectado, selector de variante, "Buscar actualización", "Reiniciar motor
  ahora" y el interruptor "Buscar versiones nuevas al arrancar".
- **Ajustes → Voz**: la misma tarjeta para whisper.cpp y el botón
  "Descargar whisper.cpp".

### 🔧 Cambios
- Config **v7**: desaparecen `buildFromSource`, `llamaRepoUrl`,
  `llamaRepoVersion`, `llamaRepoDir` y `gitBin`; entran `llm.llamaVariante`,
  `llm.autoActualizarBinarios` y `voice.stt.whisperVariante`. La migración
  olvida las rutas a binarios de los clones viejos y deja la ruta del modelo de
  voz **relativa** al `app-home` (si el proyecto se movió, lo encuentra igual).
- Gradle 9.9.3 con toolchain **JDK 21** (Gradle puede correr sobre el JDK 25
  del sistema).

### 🐛 Corregido
- llama.cpp publica **todas** sus releases como *prerelease* (y whisper.cpp sus
  `bNNNN` con binarios): se aceptan para esos repos; los borradores nunca.

## v0.14.0 (2026-10-21) — V2: modelos de voz (descarga de whisper desde Hugging Face)

### ✨ Nuevas Características

#### Se pueden descargar los modelos de voz (whisper) desde Hugging Face
- **Catálogo de modelos de voz**: los `.bin` de whisper.cpp (los que carga
  `whisper-cli`) se buscan, listan, descargan y activan **desde la pantalla
  Modelos**, con el mismo mecanismo que los modelos de LLM: barra de
  progreso real (%, MB), reanudación si se corta (`.part` + `Range`) y
  descarga en segundo plano.
- **Catálogo por defecto** con los 6 modelos oficiales de whisper.cpp
  (tiny, base, small-q5_1, medium-q5_0, large-v3-turbo-q5_0, large-v3), con
  su tamaño y para qué sirve cada uno.
- **Repo oficial a un clic**: `ggerganov/whisper.cpp` (donde viven los
  `ggml-*.bin`).
- **El binario `whisper-cli`**: se **detecta** (ruta del usuario → el clon
  local → el PATH) o se **instala** desde Ajustes → Voz (clona el repo y lo
  compila con cmake, como ya hacía la app con llama.cpp). El log queda en
  `logs/whisper-build.log`.

#### Los modelos de voz NO se mezclan con los de texto
- La pantalla Modelos tiene un segmentado **"Modelos de texto (LLM)"** /
  **"Modelos de voz (Whisper)"**: cambian el buscador, el filtro de archivos,
  el catálogo y el alta manual.
- Los catálogos son **independientes** (`llm.modelCatalog` y `voice.models`),
  en carpetas distintas (`models/` y `models/voz/`), y cada uno activa lo
  suyo: el de texto, el motor de inferencia; el de voz, el dictado local
  (`voice.stt.whisperModelPath`). Activar un modelo de voz **nunca** cambia
  el modelo del LLM (ni al revés).
- Los repos de voz se marcan con la etiqueta **"Voz"** en los resultados del
  buscador, y el botón del catálogo de voz dice **"Usar para el dictado"**
  (nunca "Usar").
- Al configurar una API, un nombre de modelo de transcripción (`whisper-1`,
  `tts-…`) se rechaza con un mensaje que manda a Ajustes → Voz, en vez de
  fallar en runtime.

#### Detalles que importan
- **El token de Hugging Face es el mismo** que el de los modelos de LLM
  (`llm.hfToken`): es la misma cuenta, no hace falta otra.
- La búsqueda de voz **no** filtra por la etiqueta `gguf` (los modelos de
  whisper.cpp no la llevan y sus archivos son `.bin`, no `.gguf`); el listado
  filtra por `ggml-*.bin`, así que no se ofrecen los `.gguf` de otros
  proyectos (que son para `transcribe.cpp`) ni los baselines de los tests.
- **La voz del chat por voz no es la del modelo**: la elige el motor de
  locución (`voice.tts.voice` y `voice.tts.speed`; con el motor del sistema
  la elige el sistema operativo). El modelo de LLM sólo aporta URL y clave.

### 🧪 Tests
- **402 tests** en total (voice-api 60, backend 253, frontend 57, llm-api 32)
  — +35.
- `VoiceModelsTest` (voice-api): qué archivos son modelos de voz y cómo es el
  catálogo por defecto.
- `WhisperManagerTest` (voice-api): dónde se busca el binario (incluidas las
  variantes de MSVC y el nombre viejo).
- `VoiceModelManagerTest` (backend): el catálogo, la descarga a medias, la
  activación (escribe la ruta **absoluta**) y que la carpeta sea propia.
- `ModelKindsTest` (frontend): qué repos y qué nombres de modelo son de voz.

### 📖 Documentación
- `docs/ARCHITECTURE.md`: sección "Modelos de voz: catálogo, descarga y
  binario (V2)", la tabla de la separación de catálogos y "la voz del chat
  por voz no es la del modelo".
- `docs/TAREAS.md`: fase V2.
- `docs/TESTING.md`, `README.md`: tests, capacidad y config de ejemplo.

## v0.13.0 (2026-10-21) — V1: voz en el chat (dictado + chat por voz)

### ✨ Nuevas Características

#### La app ahora habla y escucha
- **Dictado por voz**: el botón de micrófono del redactor graba, detecta el
  fin de la frase, transcribe y **deja el texto en el redactor**. No se envía
  solo: el usuario lo revisa y lo manda como cualquier otro mensaje.
- **Chat por voz**: el bucle `escuchar → enviar → responder → hablar`. La
  respuesta se lee en voz alta (interruptor `voice.speakAnswers`) y el ciclo
  vuelve a escuchar. Comandos `/voz`, `/dictar` y `/voz-off`.
- **No es un segundo chat**: el texto transcrito entra por
  `ChatViewModel.send()`, o sea por **el mismo camino que el chat de texto**.
  RAG, herramientas, permisos, citas y persistencia funcionan exactamente igual.

#### Módulo nuevo `voice-api`
- **`voice-api/`** (nuevo, hermano de `llm-api`): audio, dictado, locución y
  sesión de voz. Lo expone `backend` con `api(project(":voice-api"))` y lo
  hereda `frontend`. **No depende de ktor**: el HTTP es el `HttpClient` del
  JDK, igual que en `rag/retrieval/Sources.kt`. Sin SDK de voz (el mismo
  criterio que con el SDK de MCP: adoptarlo exigiría subir el toolchain).
- **Paquetes**: `voice.api` (contratos), `voice.config`, `voice.error`,
  `voice.audio`, `voice.net`, `voice.stt`, `voice.tts`, `voice.service`,
  `voice.session`.

#### Motores de voz
| Función | Motor | Notas |
|---------|-------|-------|
| Dictado | `OPENAI` | `POST /v1/audio/transcriptions` (multipart armado a mano) |
| Dictado | `WHISPER_CLI` | Local: `whisper-cli` de whisper.cpp con su modelo GGML |
| Locución | `OPENAI` | `POST /v1/audio/speech` (se pide `wav`) |
| Locución | `SYSTEM` | `powershell` (`System.Speech`), `say` o `espeak-ng` |

- **Privacidad**: con el motor local, **ningún audio sale de la máquina**.
- **Sin motor configurado, la UI lo dice**: `VoiceConfig.validate()` y
  `VoiceService` lanzan `VoiceException` (fail-fast) en vez de devolver un
  resultado vacío.
- Si la URL o la clave de voz quedan vacías, se **heredan** del motor de
  inferencia activo (`AppConfig.resolvedVoice()`).

#### Detalles que importan
- **Audio PCM 16 bits mono little-endian** en todos los contratos; el downmix y
  el remuestreo a 16 kHz son funciones **puras** (`AudioResampler`), sin I/O y
  testeables.
- **Fin de habla por RMS** (`SilenceDetector`), con umbral y topes
  configurables. Un ruido más corto que `minRecordingMs` no cuenta como frase.
- **El micrófono se cierra mientras se reproduce la respuesta**: el ciclo es
  secuencial, así que el micrófono no escucha su propia voz.
- **Sin permisos de tool para la voz**: el permiso del proyecto es para
  acciones que pide el **modelo**; el micrófono lo enciende el **usuario**, con
  un botón explícito.
- **Un solo seam** entre la voz y el chat: `ChatViewModel.voiceAnswer`
  (pregunta + `CompletableDeferred<String>`), completado en `sendInternal()` y
  en `handleCommand()`. La capa de voz no toca el bucle del agente.
- El texto del redactor se movió del composable al ViewModel
  (`ChatViewModel.composerInput`) para que el dictado pueda escribir en él.
- `cancel()` libera la espera de voz: el botón "Detener" también corta el chat
  por voz.
- Captura y reproducción con `javax.sound.sampled` (JDK): **cero dependencias
  nuevas**.

#### Ajustes y configuración
- **Ajustes → Voz** (`VoiceSettings`): interruptor, motores de dictado y
  locución, URL, clave, modelo, voz, velocidad, formato de captura, umbral de
  silencio, topes de tiempo y de caracteres hablados.
- Sección `voice` en `app-config.json`; `configVersion` **4 → 5**. La voz entra
  **apagada** (`enabled: false`, motores `NONE`): la migración es invisible para
  una instalación existente.

### 🩹 Correcciones de la misma versión

- **El scrollbar se ve en el tema oscuro**: el de Compose es negro con 12% de
  opacidad, así que sobre el fondo oscuro **era invisible** (el panel parecía
  que no se desplazaba y no se veía dónde agarrarlo). Ahora todos los
  scrollbars usan el color del tema (`onSurface`) y se highlight al pasar el
  mouse.
- **El scrollbar se mueve con el teclado**: en Compose 1.7 no es focusable ni
  atiende teclas. Ahora con `Tab` se llega al thumb y con las flechas **↑ ↓**
  se mueve el contenido (sin mouse), `Re Pág`/`Av Pág` saltan una pantalla e
  `Inicio`/`Fin` van a los extremos. La lógica está en la función pura
  `app.ui.scrollTargetForKey` (testeada).
- **Los ajustes ya se repintan**: `ChatViewModel.config` era un `var` normal y
  no estado de Compose, así que guardar un cambio **no repintaba nada**: el
  interruptor de "Voz activada" no se movía, el motor de dictado no se
  marcaba y los campos mostraban el valor viejo (aunque se guardara bien en
  el archivo). Ahora `config` es `mutableStateOf`.

### 🧪 Tests
- **376 tests** en total (voice-api 47, backend 244, frontend 53, llm-api 32)
  — +69.
- `voice-api`: `WavCodecTest` (ida y vuelta del WAV, formatos raros rechazados),
  `AudioResamplerTest` (downmix, remuestreo, audio ya en formato),
  `SilenceDetectorTest` (el silencio cierra la frase, el ruido no cuenta),
  `VoiceConfigTest` (validación fail-fast), `VoiceServiceTest` (elección de
  motor), `VoiceSessionTest` (el ciclo con dobles: texto que llega, micrófono
  que se cierra, tope de grabación, error del motor).
- `frontend`: `ChatVoiceTest` (el texto que se habla se limpia de markdown,
  código y enlaces) y `ScrollbarKeysTest` (el scrollbar con teclado: flechas,
  páginas, inicio y fin, y que nunca se pase del tope).
- `backend`: `ResolvedVoiceTest` (la voz apagada no hereda nada, la URL y la
  clave vacías se heredan del motor activo, un endpoint local no pide clave) y
  `ConfigMigrationTest` actualizado a la v5.

### 📖 Documentación
- `.agentes/plan-voz.md` (nuevo): análisis de lo que se reutiliza, decisiones
  de diseño con sus alternativas descartadas, arquitectura, tareas P0–P15,
  criterios de aceptación y riesgos.
- `docs/ARCHITECTURE.md`: sección "Voz: dictado y chat por voz (V1)", mapa del
  módulo `voice-api`, tabla de hilos, config v5 y requisitos opcionales.
- `docs/TAREAS.md`: fase V1 con lo implementado y lo pendiente.
- `README.md`: la voz como capacidad, config de ejemplo y roadmap.

## v0.12.0 (2026-10-20) — F8: cliente MCP real por stdio

### ✨ Nuevas Características

#### La app ahora habla MCP de verdad
- **Transporte stdio implementado**: el servidor MCP declarado se lanza como
  proceso hijo y se le habla **JSON-RPC 2.0** (`initialize` →
  `notifications/initialized` → `tools/list` → `tools/call`). Sus
  herramientas aparecen en el chat como `mcp__<servidor>__<herramienta>` y
  piden permiso como las demás (`/permitir-mcp`).
- **Cliente propio, sin SDK oficial**: el SDK publicado
  (`io.modelcontextprotocol:kotlin-sdk-client`) exige Kotlin ≥2.2 y ktor
  ≥3.2.3 (la última versión pide Kotlin 2.4 + ktor 3.5) y el proyecto está en
  Kotlin 2.1.0 + ktor 3.0.3: adoptarlo sería subir el toolchain de todo el
  proyecto. Como el núcleo del protocolo es chico y estable, se implementó a
  mano **detrás del mismo seam** (`McpConnector`): si algún día se actualiza
  el toolchain, el SDK entra por ahí y el resto de la app no se toca.

#### Piezas nuevas
- **`backend/rag/mcp/McpProtocol.kt`** — JSON-RPC 2.0 puro (construir y leer
  mensajes). Testeable sin IO.
- **`backend/rag/mcp/McpStdioClient.kt`** — `McpProcess` (abstracción del
  proceso hijo), `JvmMcpProcess`, `StdioMcpConnection` (lector en segundo
  plano, peticiones por id, timeout por request) y `McpStdioConnector`
  (lanza el proceso y hace el handshake). `DefaultMcpConnector` elige el
  transporte según la declaración del servidor.

#### Detalles que importan
- Los mensajes van **en una línea** (JSON compacto delimitado por `\n`), como
  exige el protocolo. El parser **ignora el ruido** que algunos servidores
  escriben en stdout y responde `-32601` a las peticiones que el servidor le
  haga al cliente.
- **stderr se drena en segundo plano**: si el servidor loguea mucho y nadie lo
  lee, el proceso se bloquea al escribir. Las últimas líneas quedan para
  diagnóstico.
- **Timeout por petición** (`mcp.timeoutMs`, 30 s): al agotarse se avisa al
  servidor con `notifications/cancelled` y la herramienta devuelve un error
  controlado (el chat no se cuelga). La cancelación externa se propaga como
  cancelación, no como error.
- **El contenido binario** (imágenes, audio, recursos embebidos) se guarda
  como adjunto del chat; el texto vuelve al modelo.
- **En Windows** los `.cmd`/`.bat` se lanzan con `cmd.exe /c` (CreateProcess
  sólo corre binarios) y la línea va entre comillas dobles extra para que las
  rutas con espacios no se rompan.
- El transporte **http** sigue sin implementarse: el estado lo dice
  explícitamente, nunca "conectado".

#### Ajustes y configuración
- **Ajustes → Herramientas**: selector de transporte (stdio / http), timeout
  de las peticiones MCP y el texto que explica qué funciona y qué no.
- `mcp.timeoutMs` en la config (30 s por defecto).
- Al cerrar la app se cierran los procesos de los servidores MCP: no quedan
  colgados por debajo.

### 🧪 Tests
- **307 tests** en total (backend 238, frontend 37, llm-api 32) — +27.
- `McpStdioClientTest` (19 casos): handshake, versión negociada, lista de
  herramientas, llamada, contenido binario, `isError`, error del protocolo,
  timeout, ruido en stdout, notificación del servidor, petición del servidor
  al cliente y cierre.
- `McpStdioProcessTest` (8 casos): el mismo protocolo contra un **proceso
  real** (la misma JVM del test hace de servidor MCP), más el manager con el
  conector real y el estado de un servidor que no se puede lanzar.

### 📖 Documentación
- `docs/PLAN-INTEGRACION.md` §9 reescrito con el cliente por stdio y el
  porqué de no usar el SDK oficial; tabla de fases con F8 en verde.
- `docs/ARCHITECTURE.md`: sección MCP con el diseño del cliente y sus
  detalles (stderr, timeout, Windows, seam).
- `README.md`: MCP como capacidad real, config de ejemplo y roadmap.

## v0.11.0 (2026-10-20) — F9: verificador determinista de citas

### ✨ Nuevas Características

#### El "no inventar" deja de ser una instrucción blanda
- **`backend/rag/engine/CitationVerifier.kt`** (nuevo): comprueba, sin llamar al
  modelo ni a la red, que cada cita `[n]` de la respuesta esté respaldada por la
  fuente que cita. Es una función pura: se testea al 100% y nunca falla por
  culpa de la red.
- Tres criterios, en orden:
  1. **Literal**: el fragmento citado aparece en la fuente (tras normalizar:
     minúsculas, sin acentos, sin puntuación, camel case partido).
  2. **Sin detalles inventados**: los nombres propios y los números de dos
     dígitos o más que dice el fragmento tienen que estar en la fuente. Es lo
     que separa una paráfrasis de una invención: si el modelo escribió "usa
     DirectX 12" y la fuente dice "usa Vulkan", la cita no está respaldada
     aunque las frases se parezcan.
  3. **Paráfrasis**: al menos el 50% de las palabras significativas del
     fragmento aparecen en la fuente. Se aceptan plurales y variaciones de
     verbo ("renderiza" / "renderizar").
- Cada cita se reporta por separado con su fragmento, su fuente y el motivo
  si no está respaldada. El informe también lista las fuentes recuperadas que
  el modelo **no** usó.

#### Distintivo en el chat
- En modo Docs, tras cada respuesta la app verifica las citas y la burbuja
  muestra **"Citas verificadas (n)"** o cuántas quedan **sin respaldo** (y
  cuántas apuntan a una fuente que no existe).
- La verificación se guarda con el mensaje (`StoredCitation`), así que el
  distintivo sigue ahí al reabrir el chat.

### 🧪 Tests
- **280 tests** en total (backend 211, frontend 37, llm-api 32).
- `CitationVerifierTest` (backend, 27 casos): cita literal, paráfrasis,
  invención de nombre propio, invención de número, fuente inexistente,
  respuesta sin citas, cita repetida, acentos, plurales y variaciones.
- `ChatMessagesTest` — la verificación de citas viaja en los dos sentidos
  (UI ↔ disco).

### 📖 Documentación
- **`docs/MANUAL-RAG.md`** (nuevo): manual de uso del FunshiEngineAI como
  fuente RAG. Cubre los dos modos (General/Docs), de dónde sale el
  conocimiento, cómo se indexa y cómo escribir para que el recuperador
  encuentre lo que querés, cómo se citan las fuentes, qué significa el
  distintivo de verificación, las herramientas disponibles, la configuración
  de referencia, recetas y problemas frecuentes.

## v0.10.0 (2026-10-20) — F7: MCP preparado, configuración v4 y tests

### ✨ Nuevas Características

#### Contrato MCP (sin SDK todavía)
- **`backend/rag/mcp/McpToolAdapter.kt`** (nuevo): los contratos del protocolo
  MCP, sin depender del SDK oficial:
  - `McpConnection` — la interfaz del seam: `listTools()`, `callTool()`,
    `close()`.
  - `McpToolDescriptor`, `McpToolResult`, `McpContent` (texto y binario).
  - `McpToolAdapter` — convierte una tool de un servidor MCP en una tool de la
    app. El nombre se califica (`mcp__servidor__herramienta`) para que dos
    servidores puedan exponer tools homónimas sin pisarse.
- La tool remota **es una tool**: misma interfaz, mismo ciclo de permisos,
  mismos adjuntos. Lo único que cambia es la categoría (`MCP`, pide permiso) y
  el origen (`ToolOrigin.MCP`).
- El contenido binario que devuelve el servidor se guarda en la carpeta del
  chat y aparece como adjunto (igual que un PDF de `latex_compile`).
- **`backend/rag/mcp/McpManager.kt`** (nuevo): administra los servidores,
  arma los adaptadores y expone el estado de cada uno (conectado, sin
  conectar y por qué). Un servidor caído no impide que los demás funcionen.
- **`backend/rag/mcp/McpConfig.kt`** (nuevo): la sección `mcp` de la config
  (servidores declarados con id, transporte, comando/URL y variables de
  entorno).
- **El transporte todavía no está implementado** y la app lo dice: el conector
  por defecto (`PendingMcpConnector`) responde "falta el cliente oficial" y
  el estado de cada servidor lo muestra. Cuando llegue el SDK, sólo cambia el
  conector: el resto de la app no se toca.

#### Registro de herramientas con origen
- `Tool` ahora declara su **origen** (`ToolOrigin.LOCAL` o `ToolOrigin.MCP`).
- `ToolRegistry` puede filtrar por origen, agregar tools y **reemplazar** las
  de un origen (las tools MCP se redescubren en caliente).

#### Configuración v4
- Secciones nuevas en `app-config.json`:
  - `tools`: interruptor general y timeout por herramienta (60 s).
  - `outputs`: carpeta de archivos del chat y topes de tamaño (5 MB por
    archivo creado, 50 MB por descarga).
  - `latex`: motor (vacío = autodetectar), timeout y tope del documento.
  - `mcp`: servidores declarados.
- **Migración automática** desde `configVersion: 3` (sin tocar la config a
  mano): las secciones nuevas entran con los mismos valores que usaban las
  constantes del código, así que una instalación migrada se comporta igual.
- Los topes, el motor de LaTeX y la carpeta de salidas **dejan de ser
  constantes**: ahora salen de la config y se editan en **Ajustes →
  Herramientas**.
- El `AgentLoop` ahora corta una herramienta que se cuelga (timeout
  configurable) y le devuelve un error al modelo en vez de dejar el chat
  esperando.

#### Pantalla de herramientas
- **Ajustes → Herramientas** (nuevo): interruptor de herramientas, timeout,
  carpeta de salidas, topes de tamaño, motor de LaTeX y la lista de servidores
  MCP (agregar, editar, habilitar, quitar).
- **`/mcp`** (nuevo): muestra el estado de los servidores MCP y cuántas
  herramientas MCP hay registradas.

### 🧪 Tests
- **Infraestructura de tests** (JUnit 5) en los cuatro módulos JVM, con
  `useJUnitPlatform()` y AWT sin escritorio. Ver `docs/TESTING.md`.
- **247 tests**, todos deterministas (sin red, sin esperas):
  - backend (182): el bucle de tool calling (`AgentLoopTest`: qué se ejecuta,
    qué se devuelve al modelo, cuándo se rinde), permisos, sanitizador, parser
    del protocolo por prompt, `latex_compile` con un motor TeX falso, tools de
    archivos y web, registro de tools, adaptador y administrador MCP, migración
    de configuración, troceador, índice BM25, base de conocimiento, motor de
    RAG y persistencia de chats.
  - frontend (33): segmentación de matemática y render, parser de markdown.
  - llm-api (32): validación fail-fast de la config del LLM y el gateway
    OpenAI-compatible (SSE, acumulación de `tool_calls`, body del request y
    clasificación de errores) contra un **servidor HTTP local** del JDK.

### 🐛 Correcciones
- **El tope de errores de herramienta nunca se alcanzaba** (F1, grave): el
  contador de fallos consecutivos se ponía en cero *al empezar* cada ronda, así
  que nunca llegaba al máximo de 3. Con una tool que fallara siempre, el bucle
  seguía dando vueltas hasta el límite de iteraciones (8) en vez de rendirse
  después de 3. Ahora sólo un **éxito** corta la racha de errores. Lo detectó
  `AgentLoopTest`.
- **Sanitizador de tool calls**: la reparación de JSON nunca se probaba cuando
  el parseo leniente tenía éxito pero la **forma** era inválida. Con comillas
  curvas el parser leniente acepta `“tool”` como clave, la forma fallaba y la
  reparación se saltaba: la llamada se rechazaba aunque el modelo la hubiera
  escrito bien. Ahora, si la forma no valida, se prueba la versión reparada
  antes de rendirse.

### 🔒 Sin cambios de comportamiento visible
- Sin `configVersion: 4`, una config v3 migrada se comporta **exactamente**
  igual que antes (mismos topes, mismo motor autodetectado, mismos permisos).
- Las herramientas MCP siguen pidiendo permiso como cualquier otra
  (`/permitir-mcp`), apagado por defecto y por chat.
- La carpeta de archivos del chat sigue siendo `app-home/outputs/<chat-id>/`.

## v0.9.0 (2026-10-20) — F5: matemática en el chat y compilación LaTeX → PDF

### ✨ Nuevas Características

#### F5a — La matemática se dibuja en el chat (JLaTeXMath, offline)
- **`frontend/app/ui/MathRender.kt`** (nuevo): renderiza una fórmula TeX a una
  imagen **en memoria** con **JLaTeXMath 1.0.7** (biblioteca de Java pura, sin
  TeX instalado y sin red). La imagen se recolorea al `onSurface` del tema, así
  que se lee igual en claro y en oscuro.
- **`frontend/app/ui/Markdown.kt`**: el parser de markdown reconoce la
  matemática como un nodo más (`MdNode.Math`). La fórmula inline (`$…$`) se
  dibuja con `appendInlineContent` en medio del párrafo; la de display
  (`$$…$$`) va como bloque centrado.
- Reglas de parsing, pensadas para no romper la prosa:
  - El `$` de cierre **no puede** ir seguido de un dígito: `$5 … $10` es texto
    común, no una fórmula.
  - Un `$` sin cerrar se queda como texto plano: con streaming es lo normal y
    no debe romper el párrafo a medio render.
  - El código en línea (`` `$x$` ``) nunca se interpreta como matemática.
- **No hace falta TeX**: la matemática del chat funciona aunque no haya ningún
  motor de LaTeX instalado (que es justo el caso de la máquina donde se
  desarrolló).

#### F5b — `latex_compile`: de LaTeX a PDF
- **`backend/rag/agent/tools/LatexTool.kt`** (nuevo): tool de la categoría
  **FILES**, así que pide permiso como `create_file` (apagado por defecto, se
  concede por chat con `/permitir-archivos`).
- **Busca el motor en el PATH**: `pdflatex` primero, `xelatex` después (sin
  lanzar procesos: sólo mira el disco). El modelo puede pedir uno u otro con
  el argumento `engine`; si pide uno que no está instalado, el error lo dice.
- **Fail-fast**: si no hay ningún motor, la herramienta devuelve un error con
  la **guía de instalación** (TeX Live o MiKTeX) en lugar de un PDF que no
  sale. Es el mismo patrón del proyecto: fallar claro y temprano.
- **Documentos parciales**: si el modelo manda un fragmento sin
  `\documentclass`, se le envuelve en un preámbulo estándar (`article`,
  `inputenc`, `amsmath`, `geometry`). Con `\documentclass` se usa tal cual.
- **Directorio de trabajo temporal**: la compilación corre en una carpeta
  aparte, así que los `.aux`, `.log` y compañía no ensucian la carpeta del
  chat. Al final sólo quedan el `.tex` y el `.pdf`.
- **Salida**: `ToolResult.Ok` con dos `Artifact` — el PDF (`application/pdf`)
  y el código fuente (`application/x-tex`) — que la UI muestra como tarjetas
  de adjunto (Abrir / Guardar).
- **Límites**: 1 MB de documento, 60 s de compilación y 60 caracteres para el
  nombre del archivo (el nombre se sanea: no puede traer rutas).

### 🔧 Cambios internos
- `ToolRegistry` arranca con `get_time`, `create_file`, `download_url`,
  `web_search`, `web_fetch` y `latex_compile`.
- `ToolContext` lleva `outputsDir`, así que `latex_compile` escribe en la
  carpeta del chat (`app-home/outputs/<chat-id>/`) y no en cualquier lado.
- Todo el I/O de `latex_compile` (escribir, compilar, copiar) corre en
  `Dispatchers.IO`.
- Dependencia nueva en `frontend`: `org.scilab.forge:jlatexmath:1.0.7`.

### 🔒 Sin cambios de comportamiento visible
- `configVersion` sigue en 3 (la config v4 llega en F7).
- Sin permiso `FILES` concedido, `latex_compile` no llega a ejecutarse.
- La matemática se dibuja siempre que el modelo escribe `$…$`: no depende de
  permisos ni de que haya TeX instalado.

---

## v0.8.0 (2026-10-20) — F4: búsqueda en la web y lectura de páginas

### ✨ Nuevas Características

#### `web_search`: buscar en la web sin clave de API
- **`backend/rag/agent/tools/WebTools.kt`** (nuevo): contrato `SearchProvider`
  (`search(query, limit)` → `List<SearchResult>`) y el resultado con `source`
  (de qué motor salió), para que el modelo pueda citarlo.
- **`DuckDuckGoProvider`** (principal): usa el HTML de `html.duckduckgo.com` y,
  como último recurso, la API de *instant answer*. Sin clave y sin cuenta.
- **`WikipediaProvider`** (respaldo): API oficial de Wikipedia en `es` y `en`,
  sin clave y sin control anti-bot.
- **`ChainSearchProvider`**: encadena los anteriores y gana el primero que
  responda. Así la herramienta **siempre** devuelve algo.
- **`WebSearchTool`**: devuelve hasta 8 resultados con título, URL, fragmento y
  motor; si no hay nada, se lo dice al modelo para que pruebe otros términos.

DuckDuckGo no publica una API sin clave y su HTML tiene un control anti-bot:
contesta con una página de verificación (HTTP 202) en lugar de resultados. El
proveedor lo sortea en tres pasos:

1. **Prepara** el cliente: visita la portada una vez y conserva un cookie jar
   en memoria (así el servidor ve una sesión normal).
2. **Reintenta**: si llega la verificación, espera 800 ms y vuelve a pedir
   (hasta 3 intentos; la verificación es intermitente).
3. **Respalda**: si aun así no hay nada, la API de instant answer.

Los anuncios patrocinados del buscador (`duckduckgo.com/y.js`) se descartan:
no son resultados orgánicos.

#### `web_fetch`: leer una página y devolverla como texto
- Trae la URL con el `HttpClient` del JDK (timeout 20 s, tope de 2 MB),
  reconoce el charset de la respuesta y sigue redirecciones.
- Convierte el HTML en texto legible: saca `script`, `style`, `noscript`,
  `svg` y `head`, pone saltos de línea en los bloques y resuelve las entidades
  HTML.
- **Detecta binarios**: si la URL es un PDF o una imagen, la herramienta no
  devuelve basura — avisa que use `download_url`, que lo baja y lo deja como
  adjunto en el chat.
- User-Agent de navegador: muchos sitios rechazan los clientes que no se
  parecen a uno.

#### Permisos de la categoría `WEB`
- `web_search` y `web_fetch` son de la categoría `WEB`: piden permiso como las
  de archivos (apagado por defecto, se concede por chat con `/permitir-web`).
  La puerta sigue siendo la misma: `ToolPermissions.authorize()`.

### 🔧 Cambios internos
- **Decodificación de entidades HTML** (`decodeEntities`): tabla de entidades
  nombradas (Latin-1, puntuación, símbolos y griegas) más las numéricas
  (`&#160;`, `&#xA9;`). Se resuelve todo en **una sola pasada**, así
  `&amp;lt;` queda `&lt;` y no `<` (decodificar dos veces rompe el texto). Los
  nombres distinguen mayúsculas: `&Aacute;` es Á y `&aacute;` es á.
- `ToolRegistry` arranca con `get_time`, `create_file`, `download_url`,
  `web_search` y `web_fetch`.
- Todo el I/O de las herramientas web corre en `Dispatchers.IO`.

### 🔒 Sin cambios de comportamiento visible
- `configVersion` sigue en 3 (la config v4 llega en F7).
- Sin permiso `WEB` concedido, las herramientas web no llegan a ejecutarse.

---

## v0.7.0 (2026-10-20) — F3: herramientas de archivos, permisos por categoría y adjuntos

### ✨ Nuevas Características

#### Permisos de herramientas: por categoría, apagados por defecto y por chat
- **`ToolCategory`** (`backend/rag/agent/Tool.kt`): `NONE` (sin efecto externo),
  `FILES`, `WEB`, `MCP`. El permiso es **por categoría**, no por herramienta:
  conceder `FILES` habilita `create_file` y `download_url`.
- **`ToolPermissions`** (`backend/rag/agent/ToolPermissions.kt`, nuevo): única
  puerta de autorización. `NONE` pasa siempre; una categoría ya concedida pasa
  sin preguntar; si no, se pide permiso al usuario.
- **`ToolContext`** lleva `chatId`, `outputsDir`, `grantedCategories` y un
  callback `requestPermission`. `PermissionRequest` (herramienta, categoría,
  resumen legible y argumentos crudos) es lo que la UI muestra.
- **Decisiones**: `ALLOW_ONCE` (sólo esa llamada), `ALLOW_ALWAYS` (además
  concede la categoría en ese chat) y `DENY`.
- **Semántica de la denegación**: la primera denegación **no** cuenta como
  error de herramienta — el modelo recibe el feedback y sigue conversando. Si
  insiste, la segunda llamada se deniega automáticamente (sin repetir el
  diálogo) y el bucle corta.
- **Por chat**: el estado vive en el nodo del chat (`StoredNode.grantedCats`) y
  se persiste en `config/chats.json`.

#### Herramientas de archivos (`backend/rag/agent/tools/FileTools.kt`, nuevo)
- **`create_file`**: escribe un archivo de texto o código en
  `app-home/outputs/<chat-id>/`. Validación estricta: el nombre no puede traer
  separadores ni `..`, la extensión tiene que estar en la lista permitida
  (`.py`, `.kt`, `.cpp`, `.glsl`, `.html`, `.css`, `.js`, `.json`, `.rs`…) y el
  contenido no puede pasar los **5 MB**. El modelo decide el nombre, nunca la
  carpeta.
- **`download_url`**: descarga una URL `http/https` a la misma carpeta, con
  tope de **50 MB**, escritura en `.part` y movimiento atómico al terminar, y
  `Mutex` por ruta (dos descargas al mismo archivo no se pisan). El nombre sale
  del `Content-Disposition` o de la URL; si falta la extensión, se deduce del
  `Content-Type`.
- Ambas herramientas son de la categoría `FILES` (piden permiso).

#### Adjuntos descargables en el chat
- **`Artifact`** en el contrato de herramientas: `ToolResult.Ok` puede llevar
  una lista de archivos producidos. `AgentEvent.ToolEnd` y `ExecutedTool` los
  propagan hasta la UI.
- **`UiAttachment` / `StoredAttachment`**: el adjunto se persiste con el
  mensaje (`StoredMessage.attachments`) y se dibuja en la burbuja.
- **`app/chat/AttachmentCard.kt`** (nuevo): tarjeta con ícono, nombre, tamaño y
  tipo MIME, y dos acciones — **Abrir** (con la app del sistema) y **Guardar…**
  (copia donde elija el usuario, con `JFileChooser` en el hilo de Swing).

#### Diálogo de permiso y comandos
- **`app/chat/PermissionDialog.kt`** (nuevo): `AlertDialog` con el resumen de
  la llamada, los argumentos crudos y tres respuestas — **Permitir siempre** /
  **Una vez** / **Cancelar**.
- **`app/chat/ChatPermissions.kt`** (nuevo): estado del permiso, granting /
  revoke por categoría y el handshake `askPermission` / `answerPermission`
  (`CompletableDeferred`; si se cancela la generación con el diálogo abierto,
  el diálogo se cierra y la cancelación se propaga).
- **Comandos**: `/permitir-archivos`, `/permitir-web`, `/permitir-mcp`,
  `/revocar-archivos`, `/revocar-web`, `/revocar-mcp` y `/permisos` (estado
  del chat activo). `/help` actualizado.
- **Cabecera del chat**: la etiqueta **"Permisos: …"** muestra las categorías
  concedidas en el chat activo.

### 🔧 Cambios internos
- `Tool` gana `category` y `describeCall(args)` (resumen legible para el
  diálogo); `ToolResult.Ok` gana `artifacts`.
- El `AgentLoop` aplica la puerta de permisos antes de ejecutar cada
  herramienta y lleva la cuenta de denegaciones.
- `ToolRegistry` arranca con `get_time`, `create_file` y `download_url`.
- HTTP con el cliente del JDK (`java.net.http.HttpClient`), igual que
  `rag/retrieval/Sources.kt`: el backend no depende de Ktor.

### 🔒 Sin cambios de comportamiento visible
- Sin herramientas de categoría sensible, el bucle se comporta igual que antes.
- `configVersion` sigue en 3 (la config v4 llega en F7); `chats.json` es
  tolerante con chats viejos (los que no tienen `grantedCats` arrancan sin
  permisos concedidos).

---

## v0.6.0 (2026-10-20) — F2: markdown y bloques de código + arquitectura modular

### ✨ Nuevas Características

#### Las respuestas del modelo se renderizan como markdown
- **`app/ui/Markdown.kt`** (nuevo): renderizador propio, sin dependencias externas.
  `parseMarkdown(src)` devuelve un árbol de `MdNode` (`Heading`, `Paragraph`, `Bullets`,
  `Code`, `Quote`, `Table`, `Divider`) y `MarkdownText` lo pinta con `AnnotatedString`.
  Los estilos en línea (`**negrita**`, `` `código` ``, `[enlace](url)`) se resuelven en
  `buildInlineAnnotated`.
- **`app/ui/CodeBlock.kt`** (nuevo): bloque de código con tokenizador y resaltado
  propios, botón **copiar** y **guardar como…** con la extensión real del lenguaje
  (`.py`, `.kt`, `.cpp`, `.glsl`, `.html`, `.css`, `.js`, `.json`, `.rs`…), con
  `JFileChooser` en el hilo de Swing.
- En `ChatPane` las respuestas del modelo pasan por `MarkdownText`; los mensajes del
  usuario siguen siendo texto plano.

### 🔧 Arquitectura: un paquete por área

- **Paquetes** reorganizados en los tres módulos (mapa completo en
  `docs/ARCHITECTURE.md`):
  - `llm-api`: `llm.api` (gateway + contratos de tools), `llm.config`, `llm.error`,
    `llm.local`, `llm.catalog`, `llm.service`.
  - `backend`: `rag.config`, `rag.store`, `rag.retrieval`, `rag.engine`, `rag.agent`.
  - `frontend`: `app` (entrada + navegación), `app.core` (estado compartido),
    `app.ui` (markdown/código), `app.chat` (chat), `app.screens` (modelos, APIs,
    ajustes).
- **Archivos grandes partidos**:
  - `ChatPane.kt` → `ChatPane` + `ChatSidebar` + `MessageBubble` + `ToolCallCard` +
    `ComposerBar`.
  - `ChatViewModel.kt` (1.158 líneas) → `ChatViewModel` (núcleo: estado, tema y flujo
    del chat) + `ChatLibrary` (árbol de chats y persistencia) + `ChatEngine` (arranque,
    gateway, documentación por motor) + `ChatCatalog` (modelos y APIs) +
    `ChatCommands` (comandos de barra) + `ChatMessages` (mapeo UI ↔ persistido).
    Como Kotlin no tiene `partial class`, las operaciones de cada área son funciones
    de extensión sobre el ViewModel: el estado sigue siendo del ViewModel, lo que se
    reparte es el código.
- Los miembros que hacen falta desde varias áreas pasan a `internal` (visibles sólo
  dentro del módulo del frontend); las pantallas importan explícitamente las
  extensiones que usan.

### 📚 Documentación
- `docs/ARCHITECTURE.md` reescrito: mapa de módulos y paquetes, flujo de tool calling
  (nativo vs. prompt, sanitizador y reglas del bucle), render markdown/código,
  organización del frontend, concurrencia, config y errores.
- `docs/TAREAS.md`: F2 marcado como implementado + tarea de modularización.
- `README.md` actualizado (estructura, pantallas, config, roadmap).

### 🔒 Sin cambios de comportamiento visible
- El modelo sigue hablando igual: el markdown sólo cambia **cómo se ve** la
  respuesta. Sin herramientas registradas el bucle es streaming de texto puro.
- `configVersion` sigue en 3 (la v4 llega con F7); ninguna migración nueva.

---

## v0.5.0 (2026-10-20) — F1: núcleo de tool calling

### ✨ Nuevas Características

#### Tool calling: el modelo ya puede pedirle acciones a la app
- **`llm-api`**: streaming tipado `Flow<LlmChunk>` (`Text` / `ToolCall`); el
  gateway OpenAI-compatible envía `tools[]` en el request, acumula los
  `delta.tool_calls` fragmentados del SSE y emite la llamada completa.
  `ChatMessage` extendido con `toolCalls`, `toolCallId` y `toolName` (protocolo
  OpenAI de resultados `role=tool`).
- **`backend/rag/agent/`** (nuevo):
  - `Tool` + `ToolSpec` + `ToolResult` (Ok/Error tipado) y `ToolContext`.
  - `ToolRegistry`: catálogo por nombre, acepta herramientas locales y (futuro)
    adaptadas de MCP.
  - `AgentLoop`: bucle modelo→herramienta→modelo (máx. 8 rondas), con los DOS
    caminos del diseño híbrido:
    - `NATIVO` en modo REMOTE (OpenAI/Groq/OpenRouter…): `tool_calls` del protocolo.
    - `POR PROMPT` en LOCAL (Phi-4-mini en llama-server): catálogo inyectado en el
      system prompt + bloque delimitado:
      ````
      ```tool_call
      {"tool":"nombre","arguments":{...}}
      ```
      ````
      y parser incremental `PromptToolParser` que retira esos bloques del texto
      visible durante el streaming.
  - `GetTimeTool`: herramienta de prueba sin permisos (fecha y hora del sistema).
- **Combo con RAG intacto**: `RagEngine.prepare()` arma system+contexto+historial;
  el loop usa esos mensajes y agrega sus rondas. `Answer`/`ask()` siguen exigiendo
  fuentes en modo DOCS.
- **UI**: tarjeta `ToolCallCard` dentro de la burbuja (nombre + argumentos +
  "Ejecutando…"/OK/Falló + resultado); persistida en `chats.json`
  (`StoredMessage.toolCards`, tolerante con chats viejos). El "Detener" corta el
  bucle completo.
- **Comando `/tools`**: lista las herramientas registradas; `/help` actualizado.

### 🔒 Sin cambios de comportamiento visible
- Sin herramientas registradas el loop es streaming de texto puro (idéntico a antes).
- `configVersion` sigue en 3 aún (config v4 llega en F7); ninguna migración nueva.

---

## v0.4.0 (2026-10-18) — Chat sin límite de tiempo, /help y encolado de mensajes

### ✨ Nuevas Características

#### Sin límite de tiempo por respuesta
- `chatTimeoutMs` pasa a **0 = sin límite** (antes 90 000 ms): una respuesta larga o un modelo lento ya no se corta con TIMEOUT.
- `LlmGateway.chatStream()` aplica `withTimeout` **sólo si `chatTimeoutMs > 0`**; con 0 la petición corre sin tope.
- Validación relajada: `chatTimeoutMs` sólo puede ser negativo para ser inválido (0 es válido).
- **Migración de config v2 → v3**: las instalaciones existentes con `90000` guardado lo migran a `0` automáticamente.

#### Comando `/help`
- `/help` lista todos los comandos (`/model`, `/model <id>`, `/thinking`, `/power`) con su uso, sin tocar el modelo.
- El placeholder del redactor ahora sugiere `/help para ver comandos`.

#### Encolado de mensajes mientras la IA responde
- El redactor **ya no se bloquea** al enviar: permanece habilitado y con el foco mientras el modelo genera.
- Lo que se escribe durante la respuesta se **encola** y **se ve en una lista** con cada texto (no sólo un contador), con "Quitar" por mensaje y "Descartar todo".
- Al terminar la respuesta, todo lo encolado se envía **como un solo texto**, un mensaje debajo del otro (`joinToString("\n\n")`).
- "Detener" descarta también la cola (nada se dispara solo después de una cancelación).

#### Acciones sobre los mensajes: Copiar y Reiniciar
- **Copiar**: botón en todas las burbujas (usuario y respuesta de la IA) que copia el contenido al portapapeles.
- **Reiniciar**: botón en la **última respuesta entregada** por el modelo que la descarta y reenvía el mensaje del usuario que la provocó, conservando el historial previo (misma semántica que "Editar y reenviar": el turno completo se repite). Inactivo mientras el modelo sigue generando.

### 🔧 Mejoras de UI/UX
- El chat **baja solo con la respuesta** durante el streaming, salvo que el usuario haya subido a leer (no se lo arrastra).
- Al entrar al chat o cambiar de conversación, la lista arranca **abajo del todo**.
- Scroll-to-bottom real: además de `scrollToItem` se empuja el scroll hasta el final del último mensaje (que puede ser más alto que el viewport).
- El foco se conserva en el redactor tras enviar (botón Enviar o Enter).
- **Scrollbar en la lista de chats** del sidebar (antes sólo la tenía el área de mensajes).
- **Scrollbar de mensajes con largo estable**: el thumb depende sólo del **largo total del chat**, no del mensaje que tiene al lado. El adapter oficial de Compose estima el total como `promedio(ítems visibles) * cantidad`, así que al desplazarse el thumb saltaba de ~32px (respuesta larga a la vista) a ~350px (mensajes cortos). El nuevo `StableChatScrollbarAdapter` acumula el tamaño medido de cada mensaje y estima los no vistos con el promedio de los ya medidos: el total converge al real a medida que se recorre la conversación.
- El scrollbar de mensajes tiene estilo propio: grosor 12dp, esquinas redondeadas, mínimo 24dp y colores de reposo/hover con la paleta actual.

### 🐛 Correcciones
- **El mensaje enviado ya siempre se ve**: al enviar, el chat baja al final incondicionalmente; el chequeo "¿está abajo?" sólo se aplica durante el streaming (justo después de agregar mensajes, el layout aún no los medía y el auto-scroll se saltaba el mensaje recién enviado).
- **Borrar chats funciona mientras la IA responde**: antes `deleteNode()` abortaba en silencio con `busy=true` (el diálogo se cerraba y nada se borraba). Ahora borra chats ajenos sin interrumpir la respuesta y, si el subárbol contiene al chat activo, corta la generación antes de borrar.
- **Una respuesta cancelada por borrar/cambiar de chat ya no se escribe en otro chat**: los callbacks de streaming guardan el chat de origen y sólo actualizan si el chat activo sigue siendo el mismo.
- **No se arrastra al usuario al final mientras la IA escribe**: el flag que gobierna el auto-follow sólo cambia cuando se mueve la **posición** de scroll (subir o bajar del usuario o nuestro). Antes dependía de "¿el último mensaje está a la vista?", y con una respuesta más alta que el viewport ese chequeo se mantenía en true: cada token volvía a arrastrar al fondo y era imposible leer la respuesta mientras se escribía.

---

## v0.3.0 (2025-10-18) — Motor de inferencia centralizado

### ✨ Nuevas Características

#### Pantalla "Motor" (antes "APIs") — gestión central del modo LOCAL/REMOTE
- Sidebar renombrado: `APIs` → **`Motor`** (colapsado: `Mot`), coherente con el título "Motor de inferencia".
- **Segmentado LOCAL/REMOTE** en la tarjeta de estado: "Modelo local" / "API remota".
  - "API remota" llama a `vm.setConfigMode("REMOTE")`, que **sincroniza el motor con lo que muestra la pantalla** (si no hay APIs guardadas muestra el error correcto y no cambia de modo).
  - "Modelo local" llama a `vm.useLocal()`.
- **Formulario dinámico**: en REMOTE muestra la colección de APIs + formulario de alta (nombre, URL base, modelo, clave) con atajos de proveedores (OpenAI, Groq, OpenRouter, Ollama, LM Studio); en LOCAL muestra el modelo local activo.
- **Prellenado**: los 4 campos del formulario arrancan con la API activa (o la primera guardada) vía `remember(vm.activeApiId, vm.apiPresets)`.
- **`listModels()` + botón "Probar conexión"**: `ChatViewModel.testApi()` hace `GET /models` contra el endpoint y reporta cuántos modelos devuelve. Envolto en `withTimeout(20_000)` + timeout friendly en 20 s si el endpoint no responde.

#### Boot por fases con porcentajes
- `boot()`: indexar docs → descargar modelo (%, MB/MB) → clonar/compilar llama.cpp si falta (%, sólo si no está) → cargar modelo en memoria (%). Cada fase emite `UiProgress` para la UI.

#### Suppliers de config `() -> LlmConfig`
- `LlmService` y `ModelManager` reciben un **supplier** en vez de una copia: los servicios leen la config en cada arranque. Sin esto, activar una API/modelo no tenía efecto en el arranque en curso.

#### Migración de config v1 → v2 (`configVersion`)
- `buildFromSource` pasa a `true` por defecto en v2 (v1 lo tenía `false`) y se eliminan las APIs localhost prefijadas que forzaban el modo remoto a un servidor local vacío.

#### LOCAL: "Descargar y usar"
- Los modelos no descargados ofrecen **"Descargar y usar"** (`downloadModel(entry, activateAfter = true)`: descarga → activa → reinicia el motor) y "Descargar" por separado. Los ya descargados usan "Usar".

### 🔧 Mejoras de UI/UX
- Layouts con **scrollbar** vertical (`VerticalScrollbar` + `rememberScrollbarAdapter`) en Motor, Config y Modelos.

### 🩹 Correcciones
- `LlmGateway.kt`: faltaba `import kotlinx.coroutines.withContext` → `listModels()` no compilaba.
- `ChatViewModel`: choque de firma JVM `setLocalPort`/`setBuildFromSource` (propiedad + función homónima) → renombradas a `changeLocalPort`/`changeBuildFromSource`.
- `testApi()`: timeout friendly en 20 s y re-lanzado real de cancelaciones (`CancellationException`).

---

## v0.2.0 (2025-10-18) — Arquitectura Reactiva + Sidebar Colapsable

### ✨ Nuevas Características

#### Sidebar Colapsable (`NavigationRailPane`)
- Ancho expandido: 200dp (etiquetas completas) / Colapsado: 72dp (letras C/M/A/⚙)
- Botón ≡/☰ para alternar con animación `animateContentSize()`
- Estado persistido en memoria durante la sesión

#### Chat No Bloqueante (Arquitectura Reactiva)
**Problema resuelto**: La UI se quedaba congelada en "Preparando el asistente..." descargando modelo (2.4 GB) + compilando llama.cpp antes de mostrar nada.

**Solución implementada**:
1. `ChatViewModel.init`: `screen = Screen.CHAT` por defecto (no `LOADING`)
2. `boot()` se lanza en background (`scope.launch`) — NO bloquea el hilo principal
3. Nueva cola `pendingMessages: MutableList<Pair<String, List<ChatMessage>>>()`
4. `send()`:
   - Si `engine != null && ready` → `sendInternal()` inmediato (streaming)
   - Si NO → encola `(text, history)` + muestra placeholder "…" en UI
5. `boot()` al terminar → `ready = true` → `processPendingMessages()` vacía la cola en orden FIFO
6. Banner superior `ModelLoadingBanner` informa progreso sin tapar el chat

#### Componentes UI Separados (Modularización)
| Archivo | Responsabilidad |
|---------|-----------------|
| `UiState.kt` | Tipos compartidos (`Screen`, `UiMessage`, `UiProgress`, `AppTheme`) |
| `NavigationRailPane.kt` | Sidebar colapsable animado |
| `ChatPane.kt` | UI chat: burbujas, input, cancelar/enviar |
| `ModelsPane.kt` | Catalogo modelos: descargar/activar/agregar HF |
| `ApisPane.kt` | APIs OpenAI-compat: guardar/activar/volver a local |
| `SettingsPane.kt` | Tema claro/oscuro, color acento, modo LOCAL/REMOTE |
| `SettingsComponents.kt` | `themeOption`, `RadioGroup` reutilizables |
| `LoadingPane.kt` | Pantalla carga completa (fallback + retry) |
| `ModelLoadingBanner.kt` | Banner no intrusivo durante carga background |
| `ChatScreen.kt` | Layout raíz: sidebar + contenido + banner condicional |
| `ChatViewModel.kt` | Lógica de negocio + estado reactivo + cola mensajes |

### 🔧 Correcciones Técnicas

- **Versiones Compose compatibles**: `compose.materialIconsExtended` vía BOM (no hardcodeado 1.7.0) → fix `NoSuchMethodError: Constraints.fitPrioritizingWidth` con Kotlin 2.1.0 / Compose Compiler 2.1.0
- **Imports limpiados**: Eliminados `material.icons.filled.*` / `outlined.*` no resueltos; usan `Icons.Filled.*` / `Icons.Outlined.*`
- **build.gradle.kts frontend**: Dependencia `compose.materialIconsExtended` del BOM de Compose Desktop 1.7.3

### 📚 Documentación

- `docs/ARCHITECTURE.md`: Documentación completa de arquitectura (módulos, flujo datos, hilos, estado, config, errores, extensibilidad)

---

## v0.1.0 (2025-10-17) — Versión Inicial Modular

- Frontend modularizado en 10 archivos Kotlin separados
- Backend RAG con BM25 + fuentes GitHub/locales
- llm-api con LOCAL (llama.cpp clonado/compilado) + REMOTE (OpenAI-compat)
- Gestión modelos: catálogo HF, descarga streaming + reanudación
- Config persistida JSON + system prompt + carpeta docs internas
- Tema dinámico claro/oscuro + color acento
- Validación fail-fast (`LlmConfig.validate()`)

---

## Próximos Pasos (Roadmap)

- [ ] Tests unitarios para `ChatViewModel` (cola mensajes, boot, cancel)
- [ ] Tests de integración para `KnowledgeBase.sync()` + `RagEngine.ask()`
- [ ] Soporte multi-ventana / pestañas de chat
- [ ] Exportar/importar conversaciones (JSON/Markdown)
- [ ] Plugin system para fuentes RAG personalizadas
- [ ] Métricas de latencia / tokens por segundo en UI