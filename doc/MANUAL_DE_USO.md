# Manual de uso — FunshiEngineAI

Guía para quien usa la app. El funcionamiento interno está en
[ARQUITECTURA.md](ARQUITECTURA.md) y los diagramas en [uml/](uml/ArquitecturaUML.es.md).

## Índice

1. [Primeros pasos](#1-primeros-pasos)
2. [La ventana](#2-la-ventana)
3. [El chat](#3-el-chat)
4. [Modo Docs: responder con tu documentación](#4-modo-docs-responder-con-tu-documentación)
5. [Herramientas y permisos](#5-herramientas-y-permisos)
6. [Servidores MCP](#6-servidores-mcp)
7. [Modelos y motor](#7-modelos-y-motor)
8. [Voz](#8-voz)
9. [Diagramas UML](#9-diagramas-uml)
10. [Ajustes](#10-ajustes)
11. [Configuración de referencia](#11-configuración-de-referencia)
12. [Problemas frecuentes](#12-problemas-frecuentes)
13. [Límites conocidos](#13-límites-conocidos)

---

## 1. Primeros pasos

### Requisitos

| Qué | Para qué | ¿Obligatorio? |
|---|---|---|
| JDK 17 o más nuevo | Lanzar Gradle. La app compila y corre con el JDK 21 del toolchain, que Gradle baja solo si falta | Sí |
| Conexión a internet la primera vez | Bajar el modelo, el `llama-server` y la documentación de GitHub | Sí, al menos una vez |
| TeX Live o MiKTeX | La herramienta `latex_compile` (la matemática del chat no lo necesita) | No |
| Micrófono y parlantes | Voz | No |

No hace falta instalar llama.cpp, whisper.cpp ni sherpa-onnx: la app baja los binarios
oficiales en la variante de tu equipo (CPU, Vulkan, CUDA o ROCm).

### Arrancar

```bash
./gradlew :frontend:run
```

El chat aparece enseguida. Mientras tanto, en segundo plano, la app indexa la
documentación, baja el modelo por defecto si falta (`Phi-4-mini-instruct-Q4_K_M.gguf`,
~2,4 GB, con reanudación) y levanta el motor. Lo que escribas antes de que termine queda
en cola y se envía solo.

### Dónde guarda las cosas

Todo vive en un directorio propio, el `app-home`:
- en desarrollo es `<raíz del repo>/app-home`;
- en una instalación es `~/.docs-chatbot`;
- se puede cambiar con `-Dapp.home=…` o `$DOCS_CHATBOT_HOME`.

El detalle de carpetas está en
[PROJECT_STRUCTURE.md](PROJECT_STRUCTURE.md#directorio-de-trabajo-app-home).

---

## 2. La ventana

A la izquierda está la barra lateral, con los chats y los destinos de la app.

| Destino | Para qué |
|---|---|
| Chats | Árbol de conversaciones con carpetas |
| Modo voz | Conversación hablada a pantalla completa |
| Diagramas UML | Editor de diagramas Mermaid con IA |
| Assets | Reservada; por ahora no hace nada |
| Modelos | Modelos de texto, de dictado y voces para leer |
| Motor y proveedores | Modelo local o API remota, claves, binarios y documentación por motor |
| MCP | Servidores MCP |
| Ajustes | Apariencia, herramientas, voz y visión |

La ventana recuerda su tamaño, su posición y si estaba maximizada.

### Atajos generales

| Atajo | Acción |
|---|---|
| Ctrl+N | Chat nuevo |
| Ctrl+K | Buscar en los chats |
| Ctrl+B | Mostrar u ocultar la barra lateral |

### Organizar los chats

- Clic derecho sobre un chat o una carpeta: renombrar, nuevo chat o carpeta adentro,
  regenerar el título y borrar.
- Arrastrar y soltar para mover chats y carpetas, también dentro de otra carpeta.
- El buscador (Ctrl+K) busca en los nombres, en las carpetas y en el texto de los
  mensajes; todas las palabras tienen que aparecer. Con ↑ y ↓ se elige y con Enter se
  abre; Esc lo limpia.
- El título de un chat nuevo se genera solo después de la primera respuesta útil.

---

## 3. El chat

### Escribir y enviar

| Tecla | Acción |
|---|---|
| Enter | Enviar |
| Shift+Enter | Salto de línea |
| Ctrl+V | Pegar una imagen del portapapeles como adjunto |
| `/` | Abre las sugerencias de comandos; Tab completa, ↑ y ↓ eligen |

Si la IA está respondiendo, lo que envíes queda **en cola** y se manda al terminar. La
cola se ve sobre el redactor y se puede vaciar o quitar de a un mensaje. **Detener**
corta la respuesta en curso.

En el menú de cada mensaje están **Copiar**, **Leer en voz alta**, **Editar y reenviar**
(tus mensajes), **Regenerar respuesta** y **Borrar**.

### Cómo se muestra la respuesta

- Markdown completo: títulos, listas, tablas, citas y enlaces.
- Bloques de código con resaltado, **Copiar** y **Guardar como…** con la extensión real
  (`.kt`, `.cpp`, `.glsl`…). Los bloques `mermaid` y `plantuml` además tienen **Abrir en
  UML**.
- Matemática TeX: `$…$` en línea y `$$…$$` en bloque. Un `$` suelto o un precio
  (`$5 y $10`) se muestran como texto.
- Las herramientas que usó el modelo aparecen como **tarjetas** (en curso, OK o falló).
  Los archivos que produjeron aparecen como adjuntos con Abrir y Guardar.

### Imágenes

Se adjuntan con el botón de imágenes, arrastrándolas al chat o pegándolas (Ctrl+V), hasta
6 por mensaje. Antes de enviarlas se pueden girar 90° o quitar. Se reducen a JPEG de 1600 px como máximo.

La imagen la ve:
- el modelo local, si tiene proyector de visión (`mmproj`);
- o la API de visión elegida en **Ajustes → Visión**.

Si nadie puede verla, la app avisa antes de enviar.

### Comandos

Los comandos se ejecutan al instante y no pasan por el modelo.

| Comando | Qué hace |
|---|---|
| `/help` | Lista los comandos |
| `/model [id]` | Lista los modelos del servicio activo o cambia el activo |
| `/thinking [off\|low\|medium\|high]` | Nivel de razonamiento (APIs que lo soportan) |
| `/power [low\|medium\|high]` | Largo de la respuesta (tokens de salida) |
| `/tools` | Herramientas que el modelo puede usar |
| `/mcp` | Estado de los servidores MCP |
| `/voz` · `/dictar` · `/voz-off` | Chat por voz, dictado al redactor y cortar ambos |
| `/permisos` | Permisos de herramientas de este chat |
| `/permitir-archivos` · `/permitir-web` · `/permitir-mcp` | Conceder una categoría en este chat |
| `/revocar-archivos` · `/revocar-web` · `/revocar-mcp` | Quitarla |

---

## 4. Modo Docs: responder con tu documentación

Sobre el chat hay dos pestañas, **General** y **Docs**. El modo queda guardado.

| Modo | Qué hace | Citas | Verificación |
|---|---|---|---|
| **General** | Conversación libre con el conocimiento propio del modelo | No | No |
| **Docs** | Responde **sólo** con lo que recuperó de tu documentación | Sí (`[1]`, `[2]`…) | Sí |

Usá **Docs** para preguntar por *tu* proyecto. Para una receta general ("¿cómo hago un
singleton en Kotlin?") usá **General**: en Docs la respuesta se limita a lo indexado.

```mermaid
flowchart LR
    A[Tus documentos] --> B["Índice<br/>(fragmentos)"]
    B --> C["Contexto<br/>[1] [2] [3]"]
    C --> D[Respuesta con citas]
    D --> E["Verificación<br/>'Citas verificadas (3)'"]
```

### 4.1 De dónde sale el conocimiento

Las fuentes se indexan juntas, y la etiqueta de la cita dice de cuál vino cada fragmento.

| Fuente | Dónde está | Etiqueta de la cita |
|---|---|---|
| Repos de GitHub | `rag.githubSources` en la config | `owner/repo: ruta/archivo.md` |
| Documentación interna | `<app-home>/internal-docs/` | `interno/internal-docs: archivo.md` |
| Documentación por motor | `<app-home>/api-docs/<id-motor>/` | `motor/<id-motor>: archivo.md` |
| Prompt del sistema | `<app-home>/config/system_prompt.md` | (no se cita) |

**Documentación interna.** Copiá los archivos en `internal-docs/` y tocá **Reindexar**,
arriba a la izquierda del chat. Se leen `.md`, `.mdx`, `.txt`, `.rst` y `.adoc`. Los PDF
y los binarios no se indexan, porque el indexador es de texto plano.

**Documentación por motor.** Cada API y el modelo local tienen su propia carpeta, que se
maneja desde **Motor y proveedores → Documentación**: los archivos se copian a esa
carpeta y se indexan solos. Sirve para lo que sólo aplica a ese motor. Al activar otro
motor se reindexa con sus documentos.

**Repos de GitHub.** En `app-config.json`:

```json
"rag": {
  "githubSources": [
    { "owner": "FunshiEngine", "repo": "FunshiEngineCLI", "ref": "", "paths": ["doc/", "README"] }
  ]
}
```

- Si `ref` está vacío, se usa la rama por defecto. También acepta un tag o un SHA.
- `paths` filtra por carpeta. Si está vacío, se indexa todo el repo.
- Para un repo privado, poné `token` en la config o la variable `GITHUB_TOKEN`.
- El zip se guarda en `<app-home>/data/cache/`. Sin red, se usa esa caché.

### 4.2 Cómo se indexa y cómo escribir para que se encuentre

1. Los documentos se dividen en fragmentos. Primero por encabezados y después por
   bloques (párrafos, tablas y código), con solapamiento. Un bloque de código no se corta
   salvo que no entre solo. Los tamaños son `chunkSize` = 1600 y `chunkOverlap` = 200
   caracteres.
2. Cada fragmento guarda la **ruta de títulos** de su sección
   (`14. Scripting C++ › 13.1 Plantilla`). Esa ruta se muestra en la cita y pesa más en la
   búsqueda.
3. La búsqueda es **BM25**, sin embeddings ni modelo. Antes de comparar, la app:
   - normaliza las palabras (minúsculas, sin acentos, camelCase partido);
   - reduce cada palabra a una raíz simple (`script`/`scripting`, `aplico`/`aplicar`);
   - quita las palabras vacías;
   - aplica algunos sinónimos de dominio ("muevo" → `fijarPosicion`).
4. Cada pregunta recupera los `topK` fragmentos más relevantes (5 por defecto). En un
   seguimiento ("¿y en C++?"), la pregunta anterior también aporta, con menos peso.

**Varios idiomas.**
- El idioma de un documento sale del sufijo del archivo (`.en.md`, `.ja.md`…). Si no
  tiene sufijo, se detecta por el contenido.
- De cada documento traducido se usa una sola versión: la del idioma de la pregunta, o
  el original si no hay traducción.
- La respuesta sale siempre en el idioma de la conversación.

**Consejos.**
- Usá en los documentos las palabras que va a usar la pregunta: BM25 no entiende sinónimos.
- Escribí una sección por concepto, con un título claro, porque el título viaja a la cita.
- Mantené las secciones entre 800 y 1500 caracteres: si son enormes, el contexto se
  diluye.
- Cortá los ejemplos de código largos.

### 4.3 Cómo se cita y cómo se verifica

El modelo cita con `[n]`, donde `n` es el orden del fragmento en el contexto. Al final de
la respuesta aparece la lista de fuentes. Después, la app **comprueba cada cita** contra
su fuente. La comprobación no usa el modelo ni la red, así que siempre da el mismo
resultado.

| Regla | Qué exige |
|---|---|
| Literal | El fragmento citado aparece en la fuente (normalizado) |
| Sin detalles inventados | Los nombres propios y los números que dice aparecen en la fuente |
| Paráfrasis | Al menos el 50 % de las palabras significativas aparecen en la fuente |

| Distintivo | Qué significa |
|---|---|
| **Citas verificadas (n)** | Todas las citas están respaldadas |
| **k citas sin respaldo** | La fuente existe pero no dice eso: el modelo inventó o exageró |
| **· m sin fuente** | El modelo citó un `[n]` que no existe |

El resultado se guarda con el mensaje. Si no aparece ningún distintivo, el modelo no
citó: la respuesta no salió de tu documentación.

**Si una cita sale sin respaldo**, abrí la fuente:
- si el dato está en otra parte del documento, es un problema de troceado (reorganizá
  los encabezados o subí `chunkSize`);
- si el dato no está, el modelo inventó, y la marca está cumpliendo su función.

El prompt de Docs está en `config/system_prompt.md`. Se relee en cada pregunta, así que
se puede editar sin reiniciar la app.

---

## 5. Herramientas y permisos

El modelo puede pedirle acciones a la app. Las herramientas se encienden o apagan todas
juntas en **Ajustes → Herramientas**, donde también se cambian los topes de la tabla.

| Herramienta | Categoría | Qué hace |
|---|---|---|
| `get_time` | — | Fecha y hora; no pide permiso |
| `create_file` | Archivos | Escribe un archivo de texto o código (hasta 5 MB) |
| `download_url` | Archivos | Descarga un archivo http/https (hasta 50 MB) |
| `latex_compile` | Archivos | Compila LaTeX a PDF (necesita `pdflatex` o `xelatex`) |
| `web_search` | Web | Busca en DuckDuckGo, con respaldo en Wikipedia |
| `web_fetch` | Web | Trae una página como texto |
| `mcp__<servidor>__<herramienta>` | MCP | Herramientas de un servidor MCP |

Los archivos van siempre a `<app-home>/outputs/<chat>/`: el modelo elige el nombre, no la
carpeta.

**Permisos.** Están apagados por defecto y se conceden **por chat** y por categoría.
Cuando el modelo pide una herramienta sin permiso, aparece un diálogo con lo que quiere
hacer y sus argumentos:

| Botón | Efecto |
|---|---|
| Permitir siempre | Concede la categoría en este chat y lo recuerda |
| Una vez | Sólo esta llamada |
| Cancelar | El modelo recibe "el usuario no autorizó"; si insiste, se corta |

También se pueden manejar con `/permitir-…`, `/revocar-…` y `/permisos`.

Lo que traen las herramientas web **no es una fuente citable**: el modelo lo usa para
responder, pero las citas `[n]` siguen apuntando a tu documentación.

---

## 6. Servidores MCP

En la pantalla **MCP** se agregan servidores con transporte stdio. Cada servidor lleva un nombre, el comando y los argumentos (uno por línea).

**Guardar y conectar** lo lanza, pide su lista de herramientas y las suma al catálogo
del modelo. **Conectar todos** reintenta todos los servidores. La pantalla muestra el
estado de cada uno (conectado y sus herramientas, o el error con el final de su stderr).
En **Ajustes de conexión** se fija el timeout de las peticiones. Un servidor caído no afecta a los
demás. En Windows, los comandos `.cmd` y `.bat` se lanzan con `cmd.exe /c`.

Las herramientas MCP usan la categoría **MCP**: hay que concederla en el chat.

---

## 7. Modelos y motor

### Modelos

La pantalla **Modelos** tiene tres catálogos:

| Catálogo | Para qué | Acciones |
|---|---|---|
| Modelos de texto (LLM) | El modelo local del chat (GGUF) | Descargar y usar, cancelar, buscar en Hugging Face, listar los `.gguf` de un repo, agregar al catálogo |
| Modelos de voz (Whisper) | El dictado local | Descargar y usar para el dictado |
| Voces para leer | La locución local (sherpa-onnx) | Descargar, probar y usar |

Las descargas se reanudan si se cortan. Usar otro modelo reinicia el motor con ese modelo.

### Motor y proveedores

| Sección | Qué hace |
|---|---|
| Motor de inferencia | **Modelo local (llama.cpp)** o **API (OpenAI-compatible)** |
| APIs | Colección de servicios con URL base, modelo y clave: Gemini, OpenAI, Ollama, LM Studio, vLLM o un servidor propio. Activar, editar, eliminar y probar la conexión |
| Claves | Una clave por proveedor, guardada aparte en `config/credentials.json`. Acepta `{env:VARIABLE}` y `{file:ruta}` |
| Binarios | Estado de `llama-server`: versión en uso, pendiente, respaldo, rotas y variante para este equipo. **Buscar actualización** y la opción **Buscar versiones nuevas al arrancar**. `whisper-cli` y `sherpa-onnx` se manejan desde **Ajustes → Voz** y **Modelos** |
| Documentación | Archivos propios de cada motor para el modo Docs |

**Actualizaciones de binarios.**
- Las versiones nuevas se bajan en segundo plano y se aplican en el próximo arranque.
- Si una versión nueva falla por su culpa, la app vuelve a la anterior y no la reinstala.
- Si falla la variante de GPU, prueba con la siguiente: por ejemplo, de CUDA pasa a
  Vulkan y después a CPU.

---

## 8. Voz

La voz se configura en **Ajustes → Voz**:

| Parte | Opciones |
|---|---|
| Dictado (audio → texto) | API OpenAI-compatible o **local (whisper.cpp)**. Idioma; si está vacío, se detecta solo |
| Locución (texto → audio) | API OpenAI-compatible, **el motor del sistema** (sin internet) o **voces neuronales locales** (sherpa-onnx) |
| Captura y lectura | Frecuencia de captura, tiempo mínimo de habla, leer las respuestas en voz alta |

Si falta un motor, la app lo dice con la guía para instalarlo. Hay tres maneras de usar
la voz:

| Modo | Cómo | Qué pasa |
|---|---|---|
| Dictado | Botón de micrófono del redactor o `/dictar` | Lo que decís se escribe en el redactor; no se envía solo |
| Chat por voz | `/voz` (se corta con `/voz-off`) | Escucha, envía, responde en voz alta y vuelve a escuchar |
| **Modo voz** | Destino **Modo voz** de la barra lateral | Lo mismo, a pantalla completa, con un avatar animado |

### Modo voz

1. Al entrar, la app prepara el micrófono y la voz. Cuando está listo, tocá **Comenzar**.
2. Hablá. La app detecta el final de la frase por el silencio, transcribe y envía.
3. Mientras el modelo piensa, si tarda más de un segundo, suena una muletilla.
4. La respuesta se lee por frases: la siguiente se prepara mientras suena la actual.
5. Al terminar vuelve a escuchar. **Interrumpir** corta la respuesta y escucha de nuevo.

El micrófono se cierra mientras la app habla, así no se escucha a sí misma. Todo queda
escrito en el chat, con las mismas herramientas, permisos y citas que el chat escrito.

---

## 9. Diagramas UML

Editor de diagramas en texto **Mermaid** con vista previa al lado. Soporta:
- diagramas de clases (`classDiagram`);
- diagramas de secuencia (`sequenceDiagram`);
- diagramas de estados (`stateDiagram-v2`);
- diagramas de flujo (`flowchart` o `graph`).

### Pestañas

- **Nuevo** crea un diagrama desde una plantilla del tipo elegido.
- **Abrir** acepta archivos y **carpetas enteras**: cada archivo con diagrama de la
  carpeta se abre en su pestaña, hasta 30 por vez. Se pueden abrir:
  - `.mmd` y `.mermaid`;
  - PlantUML (`.puml`, `.plantuml`, `.pu`), que se convierte a Mermaid;
  - Markdown y texto (`.md`, `.txt`), de los que se toma el primer bloque `mermaid`.
    Al abrir una carpeta, los que no tienen diagrama se saltean.
- Un punto en la pestaña indica cambios sin guardar. Al cerrarla, la app pregunta si
  guardar, cerrar sin guardar (el texto va al historial) o cancelar.
- Si las pestañas no entran, la fila se desplaza con la rueda del mouse o con la barra
  que aparece debajo. Al cambiar de pestaña (Ctrl+Tab, abrir, cerrar), la activa queda
  a la vista.
- Si varias pestañas se llaman igual, al lado del nombre aparece la carpeta que las
  distingue (por ejemplo `DIAGRAMAS.mmd · main/chat-ia`). La ruta completa está en el
  tooltip.
- Se pueden cerrar todas las pestañas: queda una pantalla vacía con **Nuevo** y **Abrir**.
- Las pestañas abiertas se guardan solas y vuelven al reabrir la pantalla.

| Atajo | Acción |
|---|---|
| Ctrl+S / Ctrl+Shift+S | Guardar / Guardar como |
| Ctrl+W | Cerrar la pestaña |
| Ctrl+Tab / Ctrl+Shift+Tab | Pestaña siguiente / anterior |
| Ctrl+Z | Deshacer (agrupa la escritura por palabra) |
| Ctrl+Y o Ctrl+Shift+Z | Rehacer |

Si el texto tiene un error, la vista previa sigue mostrando la última versión válida y
abajo aparece la línea con el problema. **Descargar** exporta el diagrama a Mermaid
(`.mmd`), Markdown (`.md`), SVG o PNG.

### Con IA

- **Generar** crea un diagrama a partir de una instrucción ("diagrama de clases del
  módulo de audio").
- **Corregir** arregla el diagrama actual a partir de los errores que marca el editor.

La respuesta se aplica **sólo si es un diagrama válido**, en la pestaña que hizo el
pedido. El texto anterior queda en el **historial** (las últimas 12 versiones), desde
donde se puede restaurar. Si la respuesta no sirve, el editor no se toca y el aviso de
abajo lo dice.

### Contexto de código

**Contexto** adjunta archivos o carpetas de código para que la IA los lea al generar.
Cada adjunto aparece como un chip con una × para quitarlo.

| Tope | Valor |
|---|---|
| Archivos | 40 |
| Por archivo | 32 KB (lo que pasa de eso se corta) |
| Total | 128 KB |
| Con el modelo local | Se avisa al pasar ~20 KB, lo que entra cómodo en su contexto |

Una carpeta se recorre sin entrar en `.git`, `build` ni lo que excluya su `.gitignore`.
**Si no entra entera**, se abre un panel para elegir qué cargar. El mismo panel se abre
con **doble clic en el chip de la carpeta**:

- La lista muestra las subcarpetas y los archivos, como el buscador de archivos. Clic en
  una carpeta para entrar y las migas de arriba para volver.
- Las casillas marcan archivos sueltos o carpetas enteras. La casilla de las migas marca
  todo lo de la carpeta actual.
- La barra de abajo muestra cuánto ocupa lo marcado. Con el modelo local, una marca
  señala los ~20 KB.
- **Aplicar** queda bloqueado mientras no entre.
- **Truncar** aplica la regla automática: primero los diagramas y después los archivos
  más chicos, hasta llenar el cupo.
- **Cancelar** deja lo que ya estaba cargado.

```mermaid
stateDiagram-v2
    [*] --> NoEntra: la carpeta no entra entera
    [*] --> Entra: doble clic en el chip
    NoEntra --> Entra: desmarcar o Truncar
    Entra --> NoEntra: marcar de más
    Entra --> [*]: Aplicar
    NoEntra --> [*]: Cancelar
    Entra --> [*]: Cancelar
```

Al aplicar, el aviso de abajo dice cómo quedó: "Contexto truncado: X/ quedó con N de M
archivos" o "Contexto: X/ completa".

---

## 10. Ajustes

| Sección | Qué se configura |
|---|---|
| Apariencia | Claro u oscuro, color de acento y perfiles de color guardados |
| Herramientas | Interruptor general, timeout por herramienta, carpeta y topes de las salidas (por archivo y por descarga), motor y timeout de LaTeX |
| Voz | Ver [sección 8](#8-voz) |
| Visión | Qué API ve las imágenes cuando el motor no puede |

El **perfil del asistente** (quién es y cómo habla) está en `config/perfil.md` y se
antepone al prompt de cada modo.

---

## 11. Configuración de referencia

Todo vive en `<app-home>/config/app-config.json`, que se crea en el primer arranque. Las
claves de API no van ahí sino en `credentials.json`. Lo que afecta al modo Docs:

```json
{
  "rag": {
    "githubSources": [
      { "owner": "FunshiEngine", "repo": "FunshiEngineCLI", "ref": "", "paths": ["doc/", "README"], "token": "" }
    ],
    "internalDocsDirs": ["internal-docs"],
    "extensions": ["md", "mdx", "txt", "rst", "adoc"],
    "systemPromptFile": "config/system_prompt.md",
    "cacheDir": "data/cache",
    "chunkSize": 1600,
    "chunkOverlap": 200,
    "topK": 5,
    "historyTurns": 6
  }
}
```

| Clave | Efecto |
|---|---|
| `extensions` | Qué formatos se indexan (siempre texto plano) |
| `chunkSize` / `chunkOverlap` | Tamaño de los fragmentos; subilo si las secciones son largas |
| `topK` | Fragmentos que van al contexto: subilo (8–10) si las respuestas quedan cortas, bajalo si el modelo se confunde |
| `historyTurns` | Turnos de conversación que se conservan |
| `systemPromptFile` | Ruta del prompt; se relee en cada pregunta |

Las otras secciones son:
- `llm`: motor, modelo, puerto y APIs;
- `tools`: interruptor y timeout;
- `outputs`: carpetas y topes;
- `latex`: motor y timeout;
- `mcp`: servidores y timeout;
- `voice`: dictado, locución y captura;
- `ui`: tema, ventana y barra lateral.

Casi todo se cambia desde la interfaz. Cada vez que el formato cambia, la config se
migra sola.

---

## 12. Problemas frecuentes

| Síntoma | Causa probable | Qué hacer |
|---|---|---|
| "No encuentro eso en la documentación" | La recuperación no trajo nada relevante | Usá los términos del documento; subí `topK`; revisá que esté indexado y tocá **Reindexar** |
| No aparece el distintivo de citas | El modelo no citó | Reforzá la regla de citar en `system_prompt.md` |
| "k citas sin respaldo" o "m sin fuente" | El modelo inventó un dato o un número de cita | Es la marca funcionando: revisá la fuente |
| GitHub no baja nada | Repo privado sin token o sin red | `GITHUB_TOKEN`; sin red se usa la caché |
| El motor local no arranca | Falta memoria, el puerto está ocupado o el modelo está dañado | El error trae el final del log; probá otro modelo o puerto en **Motor y proveedores** |
| "No se pudo usar la API" | URL o clave incorrectas | **Motor y proveedores → Probar conexión** |
| El modelo no ve la imagen | El motor no tiene visión | Elegí una API en **Ajustes → Visión** o un modelo con `mmproj` |
| `latex_compile` falla | No hay LaTeX instalado | Instalá TeX Live o MiKTeX; la herramienta devuelve la guía |
| El dictado no arranca | Falta whisper.cpp o su modelo | **Modelos → Modelos de voz** o **Ajustes → Voz** |
| La IA de UML "no devolvió un diagrama válido" | La respuesta no parseó | Reintentá con una instrucción más concreta o usá **Corregir** |
| Una carpeta de contexto no entra | Pasa de 40 archivos o 128 KB | Desmarcá en el panel o tocá **Truncar** |

---

## 13. Límites conocidos

- **Sin embeddings.** La búsqueda es por palabras (BM25). Una paráfrasis lejana puede no
  encontrarse, mientras que los términos técnicos exactos funcionan bien.
- **Sin PDF ni OCR en el índice.** Hay que convertir el PDF a texto y guardarlo como
  `.md`.
- **La verificación informa, no corrige.** No regenera ni bloquea la respuesta.
- **Diagramas.** El editor entiende cuatro tipos de Mermaid. Con otra cabecera (gantt,
  pie, ER…) marca un error en la primera línea.
- **MCP.** Sólo hay transporte stdio; el HTTP todavía no está implementado.
