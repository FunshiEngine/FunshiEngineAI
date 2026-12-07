package uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import uml.layout.Ancla
import uml.layout.Caja
import uml.layout.Escena
import uml.layout.FormaCaja
import uml.layout.Linea
import uml.layout.LineaVida
import uml.layout.Punto
import uml.layout.Texto
import uml.layout.construirEscena
import uml.mermaid.ResultadoMermaid
import uml.mermaid.esLenguajeUml
import uml.mermaid.extraerMermaid
import uml.mermaid.parsear
import uml.mermaid.tipoDeCabecera
import uml.model.ClassDiagram
import uml.model.DireccionFlujo
import uml.model.EstadoTipo
import uml.model.FlowDiagram
import uml.model.FormaNodo
import uml.model.RelacionTipo
import uml.model.SequenceDiagram
import uml.model.StateDiagram
import uml.model.UmlKind
import uml.plantuml.convertirPlantUml
import uml.render.SvgExporter
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MermaidCodecTest {

    @Test
    fun `clases con estereotipo miembros y relaciones`() {
        val r = parsear(
            """
            classDiagram
                class Animal {
                    <<abstract>>
                    +String nombre
                    +comer()
                }
                class Perro {
                    +ladrar()
                }
                Animal <|-- Perro
                Perro "1" *-- "0..*" Pulga : tiene
                Animal o-- Collar
                Perro ..> Ladrido : usa
            """.trimIndent(),
        )
        assertTrue(r.valido, "errores: ${r.errores}")
        val d = r.diagrama as ClassDiagram
        assertEquals(5, d.clases.size)
        val animal = d.clases.first { it.id == "Animal" }
        assertEquals("abstract", animal.estereotipo)
        assertEquals(listOf("+String nombre"), animal.atributos)
        assertEquals(listOf("+comer()"), animal.metodos)
        assertEquals(4, d.relaciones.size)

        val herencia = d.relaciones.first { it.tipo == RelacionTipo.HERENCIA }
        assertEquals("Perro", herencia.origen)
        assertEquals("Animal", herencia.destino)

        val composicion = d.relaciones.first { it.tipo == RelacionTipo.COMPOSICION }
        assertEquals("Pulga", composicion.origen)
        assertEquals("Perro", composicion.destino)
        assertEquals("0..*", composicion.multOrigen)
        assertEquals("1", composicion.multDestino)
        assertEquals("tiene", composicion.etiqueta)

        val agregacion = d.relaciones.first { it.tipo == RelacionTipo.AGREGACION }
        assertEquals("Collar", agregacion.origen)
        assertEquals("Animal", agregacion.destino)

        val dependencia = d.relaciones.first { it.tipo == RelacionTipo.DEPENDENCIA }
        assertEquals("Perro", dependencia.origen)
        assertEquals("Ladrido", dependencia.destino)
    }

    @Test
    fun `secuencia con marcos ramas y notas`() {
        val r = parsear(
            """
            sequenceDiagram
                autonumber
                actor U as Usuario
                participant S as Servidor
                U->>S: peticion
                alt sale bien
                    S-->>U: respuesta
                else falla
                    S-->>U: error
                end
                Note over U,S: fin del turno
            """.trimIndent(),
        )
        assertTrue(r.valido)
        val d = r.diagrama as SequenceDiagram
        assertEquals(2, d.participantes.size)
        assertTrue(d.participantes.first { it.id == "U" }.actor)
        assertEquals("Usuario", d.participantes.first { it.id == "U" }.nombre)
        assertEquals(3, d.mensajes.size)
        assertTrue(d.mensajes[1].punteada)
        assertEquals(1, d.marcos.size)
        assertEquals(1, d.marcos[0].ramas.size)
        assertEquals(1, d.notas.size)
        assertEquals(listOf("U", "S"), d.notas[0].sobre)
    }

    @Test
    fun `estados con inicio y fin`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> Inactivo
                Inactivo --> Activo : iniciar
                Activo --> [*]
            """.trimIndent(),
        )
        assertTrue(r.valido)
        val d = r.diagrama as StateDiagram
        assertEquals(4, d.estados.size)
        assertTrue(d.estados.any { it.tipo == EstadoTipo.INICIO })
        assertTrue(d.estados.any { it.tipo == EstadoTipo.FIN })
        assertEquals(3, d.transiciones.size)
        assertEquals("iniciar", d.transiciones[1].etiqueta)
    }

    @Test
    fun `flujo con formas etiquetas y direccion`() {
        val r = parsear(
            """
            flowchart LR
                A[Inicio] --> B{Decidir}
                B -->|si| C[Fin]
                B -- no --> D(Espera)
                C --> D
            """.trimIndent(),
        )
        assertTrue(r.valido, "errores: ${r.errores} avisos: ${r.avisos}")
        val d = r.diagrama as FlowDiagram
        assertEquals(DireccionFlujo.IZQUIERDA_DERECHA, d.direccion)
        assertEquals(4, d.nodos.size)
        assertEquals(FormaNodo.ROMBO, d.nodos.first { it.id == "B" }.forma)
        assertEquals(FormaNodo.REDONDEADO, d.nodos.first { it.id == "D" }.forma)
        assertEquals("Decidir", d.nodos.first { it.id == "B" }.etiqueta)
        assertEquals(4, d.aristas.size)
        assertEquals("no", d.aristas.first { it.etiqueta == "no" }.etiqueta)
        assertEquals(2, d.aristas.count { it.de == "B" })
    }

    @Test
    fun `cabecera y lenguaje reconocidos`() {
        assertEquals(UmlKind.CLASES, tipoDeCabecera("classDiagram"))
        assertEquals(UmlKind.FLUJO, tipoDeCabecera("graph TD;"))
        assertNull(tipoDeCabecera("notas"))
        assertTrue(esLenguajeUml("mermaid"))
        assertTrue(esLenguajeUml("PlantUML"))
        assertTrue(!esLenguajeUml("kotlin"))
    }

    @Test
    fun `extrae bloque de una respuesta con varios fences`() {
        val md = """
            Antes.

            ```kotlin
            val x = 1
            ```

            ```mermaid
            classDiagram
                class A
            ```
        """.trimIndent()
        val mermaid = extraerMermaid(md)
        assertNotNull(mermaid)
        assertTrue(mermaid!!.startsWith("classDiagram"))
        assertTrue(mermaid.contains("class A"))
    }

    @Test
    fun `sin cabecera hay error con linea`() {
        val r = parsear("Hola\nclass A")
        assertTrue(!r.valido)
        assertEquals(1, r.errores.first().linea)
    }

    @Test
    fun `lineas raras son avisos y no rompen`() {
        val r: ResultadoMermaid = parsear(
            """
            classDiagram
                class A
                esto no es mermaid
                A --> B
            """.trimIndent(),
        )
        assertTrue(r.valido)
        assertEquals(1, r.avisos.size)
        assertEquals(1, (r.diagrama as ClassDiagram).relaciones.size)
    }

    @Test
    fun `plantuml de clases se convierte a mermaid valido`() {
        val puml = """
            @startuml
            class Agente {
              +correr()
            }
            interface Herramienta
            Agente --> Herramienta
            @enduml
        """.trimIndent()
        val mermaid = convertirPlantUml(puml).getOrThrow()
        val r = parsear(mermaid)
        assertTrue(r.valido, "errores: ${r.errores}\n$mermaid")
        val d = r.diagrama as ClassDiagram
        assertTrue(d.clases.any { it.id == "Agente" && it.metodos.contains("+correr()") })
        assertTrue(d.clases.any { it.id == "Herramienta" && it.estereotipo == "interface" })
        assertTrue(d.relaciones.any { it.tipo == RelacionTipo.ASOCIACION })
    }

    @Test
    fun `plantuml sin bloque falla con mensaje`() {
        val r = convertirPlantUml("class A")
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("@startuml"))
    }

    @Test
    fun `layout de secuencia dibuja lineas de vida y cajas`() {
        val r = parsear(
            """
            sequenceDiagram
                participant A
                participant B
                A->>B: hola
                B-->>A: chau
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        assertTrue(escena.ancho > 300f)
        assertTrue(escena.alto > 150f)
        assertEquals(2, escena.elementos.filterIsInstance<LineaVida>().size)
        assertEquals(2, escena.elementos.filterIsInstance<Caja>().size)
    }

    @Test
    fun `layout de clases mantiene la herencia arriba`() {
        val r = parsear(
            """
            classDiagram
                class Hijo
                class Padre
                Hijo --|> Padre
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val cajas = escena.elementos.filterIsInstance<Caja>()
        assertEquals(2, cajas.size)
        val padre = cajas.first { it.titulo.contains("Padre") }
        val hijo = cajas.first { it.titulo.contains("Hijo") }
        assertTrue(padre.y < hijo.y, "el padre debe quedar arriba")
    }

    @Test
    fun `un diagrama de dependencias arma capas y ninguna flecha atraviesa una caja`() {
        val r = parsear(
            """
            classDiagram
                class ChatIA
                class Controller
                class Reducer
                class Estado
                class Conversaciones
                class Pedido
                class Titulo
                class Conocimiento
                class Politica
                class Vigilancia
                ChatIA ..> Controller
                ChatIA ..> Conocimiento
                Controller *-- Reducer
                Controller ..> Estado
                Controller ..> Conversaciones
                Controller ..> Pedido
                Controller ..> Titulo
                Conversaciones ..> Politica
                Pedido ..> Vigilancia
                ChatIA ..> Vigilancia
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val cajas = escena.elementos.filterIsInstance<Caja>()
        fun caja(nombre: String) = cajas.first { nombre in it.titulo }
        assertTrue(caja("ChatIA").y < caja("Controller").y, "quien usa queda arriba")
        assertTrue(caja("Controller").y < caja("Reducer").y, "el todo queda arriba de la parte")
        assertTrue(caja("Pedido").y < caja("Vigilancia").y)
        assertTrue(cajas.map { it.y }.distinct().size >= 3, "con sólo dependencias igual hay varias filas")
        for (linea in escena.elementos.filterIsInstance<Linea>()) {
            for ((p, q) in linea.puntos.zipWithNext()) {
                for (c in cajas) {
                    assertFalse(
                        segmentoCruza(p, q, c),
                        "un tramo de ${linea.puntos} atraviesa la caja ${c.titulo}",
                    )
                }
            }
        }
    }

    @Test
    fun `dos padres que llegan a la misma clase no comparten carril ni entrada`() {
        val r = parsear(
            """
            classDiagram
                class A
                class B
                class C
                A ..> C
                B ..> C
            """.trimIndent(),
        )
        val lineas = construirEscena(r.diagrama!!).elementos.filterIsInstance<Linea>()
        assertEquals(2, lineas.size)
        val (l1, l2) = lineas
        assertNotEquals(l1.puntos[1].y, l2.puntos[1].y, "cada padre baja por su carril")
        assertNotEquals(l1.puntos.last().x, l2.puntos.last().x, "entran por puntos distintos de C")
    }

    @Test
    fun `transicion que salta capas rodea las cajas`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> A
                A --> B: paso
                B --> C: paso
                C --> D: paso
                A --> D: salta
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val saltos = escena.elementos.filterIsInstance<Linea>().filter { it.puntos.size == 6 }
        assertEquals(1, saltos.size)
        assertTrue(escena.elementos.filterIsInstance<Texto>().any { it.texto == "salta" })
        val cajas = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isNotEmpty() }
        val intermedias = cajas.filter { it.titulo.contains("B") || it.titulo.contains("C") }
        assertEquals(2, intermedias.size)
        val derecha = intermedias.maxOf { it.x + it.ancho }
        assertTrue(
            saltos.single().puntos.any { it.x > derecha },
            "la transición larga debe buscar el canal a la derecha de las cajas intermedias",
        )
    }

    @Test
    fun `un diagrama complejo no superpone etiquetas y deja el final abajo`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> Inactivo
                Inactivo --> Activo: iniciar
                Activo --> Procesando: enviar
                Procesando --> Activo: listo
                Procesando --> Error: falla
                Error --> Inactivo: reiniciar
                Error --> Activo: reintentar
                Activo --> Pausado: pausar
                Pausado --> Activo: reanudar
                Pausado --> Inactivo: cancelar
                Activo --> EsperandoPermiso: pedir permiso
                EsperandoPermiso --> Activo: permitido
                EsperandoPermiso --> Inactivo: denegado
                Procesando --> EsperandoRed: sin red
                EsperandoRed --> Procesando: red ok
                EsperandoRed --> Error: timeout
                Activo --> [*]: cerrar
                Pausado --> [*]
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val cajas = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isNotEmpty() }
        val fin = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isEmpty() && it.forma == FormaCaja.ELIPSE }
        assertTrue(fin.isNotEmpty(), "el estado final tiene que existir")
        assertTrue(
            cajas.all { it.y + it.alto < fin.maxOf { f -> f.y } },
            "el estado final va debajo de todos los estados",
        )
        verificarEtiquetas(escena)
        verificarAristas(escena)
    }

    @Test
    fun `un diagrama de 37 transiciones mantiene los invariantes`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> Inactivo
                Inactivo --> Listo: cargar
                Listo --> Editando: editar
                Editando --> Guardando: guardar
                Guardando --> Listo: ok
                Guardando --> ErrorGuardado: falla
                ErrorGuardado --> Editando: reintentar
                ErrorGuardado --> Inactivo: descartar
                Editando --> Seleccionando: seleccionar
                Seleccionando --> Editando: soltar
                Seleccionando --> Copiando: copiar
                Copiando --> Editando: pegar
                Editando --> Deshaciendo: deshacer
                Deshaciendo --> Editando: hecho
                Editando --> Buscando: buscar
                Buscando --> Editando: cerrar
                Buscando --> Reemplazando: reemplazar
                Reemplazando --> Editando: aplicar
                Reemplazando --> ErrorBusqueda: falla
                ErrorBusqueda --> Buscando: reintentar
                ErrorBusqueda --> Editando: cancelar
                Editando --> Sincronizando: sincronizar
                Sincronizando --> Listo: subir
                Sincronizando --> SinRed: sin red
                SinRed --> Sincronizando: red ok
                SinRed --> ErrorSincronizacion: timeout
                ErrorSincronizacion --> Listo: reintentar
                ErrorSincronizacion --> Inactivo: descartar
                Editando --> Exportando: exportar
                Exportando --> Listo: exportado
                Exportando --> ErrorExportacion: falla
                ErrorExportacion --> Editando: reintentar
                ErrorExportacion --> Listo: descartar
                Listo --> Bloqueado: bloquear
                Bloqueado --> Inactivo: desbloquear
                Listo --> [*]: cerrar
                Inactivo --> [*]: salir
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val cajas = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isNotEmpty() }
        assertEquals(17, cajas.size)
        val fin = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isEmpty() && it.forma == FormaCaja.ELIPSE }
        assertTrue(
            cajas.all { it.y + it.alto < fin.maxOf { f -> f.y } },
            "el estado final va debajo de todos los estados",
        )
        verificarEtiquetas(escena)
        verificarAristas(escena)
    }

    private data class Eti(val x: Float, val y: Float, val ancho: Float, val texto: String)

    private fun etiquetasDe(escena: Escena): List<Eti> = buildList {
        for (e in escena.elementos) {
            when (e) {
                is Texto -> if (e.texto.isNotBlank() && e.tamano <= 13f) {
                    val w = e.texto.length * 7.2f
                    val x = if (e.ancla == Ancla.CENTRO) e.x - w / 2f else e.x
                    add(Eti(x, e.y - 11f, w, e.texto))
                }
                is Linea -> e.etiqueta?.takeIf { it.isNotBlank() }?.let {
                    val w = it.length * 7.2f
                    add(Eti(e.etiquetaX - w / 2f, e.etiquetaY - 11f, w, it))
                }
                else -> Unit
            }
        }
    }

    private fun verificarEtiquetas(escena: Escena) {
        val etiquetas = etiquetasDe(escena)
        for (i in etiquetas.indices) {
            for (j in i + 1 until etiquetas.size) {
                val a = etiquetas[i]
                val b = etiquetas[j]
                val choca = a.x < b.x + b.ancho && b.x < a.x + a.ancho &&
                    a.y < b.y + 13f && b.y < a.y + 13f
                assertTrue(!choca, "las etiquetas '${a.texto}' y '${b.texto}' no pueden superponerse")
            }
        }
    }

    private fun verificarAristas(escena: Escena) {
        val todas = escena.elementos.filterIsInstance<Caja>()
        val minIzq = todas.minOf { it.x }
        val maxDer = todas.maxOf { it.x + it.ancho }
        val lineas = escena.elementos.filterIsInstance<Linea>()
        assertTrue(
            lineas.any { l -> l.puntos.size == 6 && l.puntos.any { it.x < minIzq } },
            "algunas vueltas deben rodear por la izquierda",
        )
        assertTrue(
            lineas.any { l -> l.puntos.size == 6 && l.puntos.any { it.x > maxDer } },
            "otras vueltas deben rodear por la derecha",
        )
        for (linea in lineas) {
            for (k in 0 until linea.puntos.size - 1) {
                val p = linea.puntos[k]
                val q = linea.puntos[k + 1]
                val atravesada = todas.firstOrNull { cruzaCaja(p.x, p.y, q.x, q.y, it) }
                assertTrue(
                    atravesada == null,
                    "la arista '${linea.etiqueta ?: "(sin etiqueta)"}' atraviesa '${atravesada?.titulo}'",
                )
            }
        }
    }

    private fun cruzaCaja(x1: Float, y1: Float, x2: Float, y2: Float, c: Caja): Boolean {
        val minX = c.x + 2f
        val maxX = c.x + c.ancho - 2f
        val minY = c.y + 2f
        val maxY = c.y + c.alto - 2f
        if (maxX <= minX || maxY <= minY) return false
        val dx = x2 - x1
        val dy = y2 - y1
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x1 - minX, maxX - x1, y1 - minY, maxY - y1)
        var t0 = 0f
        var t1 = 1f
        for (k in p.indices) {
            if (p[k] == 0f) {
                if (q[k] < 0f) return false
            } else {
                val t = q[k] / p[k]
                if (p[k] < 0f) t0 = maxOf(t0, t) else t1 = minOf(t1, t)
                if (t0 > t1) return false
            }
        }
        return true
    }

    @Test
    fun `un ciclo de estados apila la cadena y manda la vuelta por el costado`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> Inactivo
                Inactivo --> Activo: iniciar
                Activo --> Procesando: enviar
                Procesando --> Activo: listo
                Activo --> [*]
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val cajas = escena.elementos.filterIsInstance<Caja>().filter { it.titulo.isNotEmpty() }
        fun caja(nombre: String) = cajas.single { c -> c.titulo.any { it.contains(nombre) } }

        val yInactivo = caja("Inactivo").y
        val yActivo = caja("Activo").y
        val yProcesando = caja("Procesando").y
        assertTrue(
            yInactivo < yActivo && yActivo < yProcesando,
            "con un ciclo la cadena debe apilarse en orden, sin saltos de capa",
        )

        val derecha = escena.elementos.filterIsInstance<Caja>().maxOf { it.x + it.ancho }
        val procesando = caja("Procesando")
        val activo = caja("Activo")
        val vueltas = escena.elementos.filterIsInstance<Linea>().filter { l ->
            l.puntos.size == 6 && kotlin.math.abs(l.puntos.last().y - activo.y) < 0.5f
        }
        assertEquals(1, vueltas.size, "la vuelta tiene que rodear por un canal a la derecha")
        val vuelta = vueltas.single()
        assertEquals(procesando.x + procesando.ancho - 14f, vuelta.puntos.first().x, 0.5f)
        assertEquals(procesando.y + procesando.alto, vuelta.puntos.first().y, 0.5f)
        assertTrue(vuelta.puntos.any { it.x > derecha }, "la vuelta debe pasar por fuera de las cajas")
        assertEquals(activo.x + activo.ancho - 16f, vuelta.puntos.last().x, 0.5f)
        assertEquals(activo.y, vuelta.puntos.last().y, 0.5f)

        val etiquetas = escena.elementos.filterIsInstance<Texto>()
        val listo = etiquetas.single { it.texto == "listo" }
        val enviar = escena.elementos.filterIsInstance<Linea>().single { it.etiqueta == "enviar" }
        assertTrue(
            kotlin.math.abs(enviar.etiquetaX - listo.x) > 20f ||
                kotlin.math.abs(enviar.etiquetaY - listo.y) > 12f,
            "las etiquetas del avance y de la vuelta no pueden quedar encimadas",
        )
    }

    @Test
    fun `la etiqueta de una flecha vertical se corre al costado`() {
        val r = parsear(
            """
            stateDiagram-v2
                [*] --> Inactivo
                Inactivo --> Activo: iniciar
                Activo --> [*]
            """.trimIndent(),
        )
        val escena = construirEscena(r.diagrama!!)
        val linea = escena.elementos.filterIsInstance<Linea>().single { it.etiqueta == "iniciar" }
        val xFlecha = linea.puntos[1].x
        assertTrue(
            linea.etiquetaX - xFlecha > 20f,
            "con una flecha vertical el texto no puede quedar centrado sobre ella",
        )
    }

    @Test
    fun `svg bien formado y con escapes`() {
        val r = parsear(
            """
            classDiagram
                class A {
                    +Lista<String> datos
                }
                class B
                A --> B : usa
            """.trimIndent(),
        )
        val svg = SvgExporter.exportar(construirEscena(r.diagrama!!))
        assertTrue(svg.startsWith("<?xml"))
        assertTrue(svg.contains("<svg"))
        assertTrue(svg.contains("&lt;String&gt;"))
        assertTrue(svg.contains("marker-end=\"url(#flecha)\""))
        val fabrica = DocumentBuilderFactory.newInstance()
        val documento = fabrica.newDocumentBuilder()
            .parse(ByteArrayInputStream(svg.toByteArray(Charsets.UTF_8)))
        assertEquals("svg", documento.documentElement.tagName)
    }

    /** ¿El tramo ortogonal p-q pasa por el interior de la caja (sin contar el borde)? */
    private fun segmentoCruza(p: Punto, q: Punto, c: Caja): Boolean {
        val x1 = minOf(p.x, q.x)
        val x2 = maxOf(p.x, q.x)
        val y1 = minOf(p.y, q.y)
        val y2 = maxOf(p.y, q.y)
        return x1 < c.x + c.ancho - 1f && x2 > c.x + 1f && y1 < c.y + c.alto - 1f && y2 > c.y + 1f
    }
}
