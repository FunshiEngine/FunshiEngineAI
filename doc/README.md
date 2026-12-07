# Documentación — FunshiEngineAI

| Documento | Tipo | Contenido |
|---|---|---|
| [ARQUITECTURA.md](ARQUITECTURA.md) | Arquitectura | Capas, módulos, flujos principales, concurrencia, binarios externos, datos en disco, errores y puntos de extensión |
| [uml/ArquitecturaUML.es.md](uml/ArquitecturaUML.es.md) | Diagramas | Capas, componentes, secuencias, estados, flujos, despliegue, dependencias externas y patrones |
| [uml/DiagramaClases.es.md](uml/DiagramaClases.es.md) | Diagramas | Clases por módulo: binarios, llm-api, voice-api, backend, uml y frontend |
| [PROJECT_STRUCTURE.md](PROJECT_STRUCTURE.md) | Estructura | Árbol de módulos y paquetes, dependencias, decisiones de diseño, `app-home` y multiplataforma |
| [MANUAL_DE_USO.md](MANUAL_DE_USO.md) | Uso | Chat, modo Docs (fuentes, indexación, citas y su verificación), herramientas, MCP, modelos, voz, diagramas UML, ajustes y problemas frecuentes |
| [TESTING.md](TESTING.md) | Tests | Cómo correrlos, dónde viven y qué reglas siguen |

## Diagramas

Los diagramas están en [Mermaid](https://mermaid.js.org/) dentro del Markdown: GitHub,
GitLab y la mayoría de los editores (VS Code con la extensión de Mermaid, los IDE de
JetBrains) los muestran sin pasos extra. Son las mismas convenciones que la
documentación de FunshiEngineCLI.

Cuando cambia la arquitectura (un módulo, un flujo o una clase pública nueva), se
actualiza `ARQUITECTURA.md` junto con el diagrama afectado.
