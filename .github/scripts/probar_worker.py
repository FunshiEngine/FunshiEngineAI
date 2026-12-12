"""Habla con `FunshiEngineAI --asset-worker` como lo hace FunshiEngineAssets.

FunshiEngineAssets (src/ia/IaAssetsBridge.cpp) lanza el worker con pipes,
escribe UNA linea JSON, cierra stdin, lee la PRIMERA linea de stdout y espera
a que el proceso termine. Este script hace lo mismo con el binario que se le
pase y falla si la respuesta no es la esperada.

Uso: python probar_worker.py <ejecutable> [args...]

Con la variable VERSION_ESPERADA, ademas comprueba que el worker informe esa
version (la de appVersion en gradle.properties, la misma del instalador).
"""

import json
import os
import subprocess
import sys
import tempfile

PEDIDOS = [
    # (pedido, comprobacion de la respuesta)
    (
        {"id": 1, "command": "worker.capabilities"},
        lambda r: r.get("ok") is True
        and r.get("id") == 1
        and r["result"].get("worker") == "FunshiEngineAI"
        and "pixel.agent" in r["result"].get("capabilities", []),
    ),
    (
        # Sin FunshiAssets registrado: tiene que volver como error JSON, no romperse.
        {"id": 2, "command": "pixel.generate_agent", "args": {"prompt": "un cofre", "output": "cofre.png"}},
        lambda r: r.get("ok") is False
        and r.get("id") == 2
        and r["error"].get("code") == "missing_funshi_assets",
    ),
]


def main() -> int:
    # La consola de Windows en CI usa cp1252: sin esto, imprimir la respuesta
    # rompe el script antes de llegar a la comprobacion.
    sys.stdout.reconfigure(encoding="utf-8", errors="backslashreplace")
    sys.stderr.reconfigure(encoding="utf-8", errors="backslashreplace")
    comando = sys.argv[1:]
    if not comando:
        print("uso: probar_worker.py <ejecutable> [args...]", file=sys.stderr)
        return 2
    fallos = 0
    esperada = os.environ.get("VERSION_ESPERADA", "").strip()
    pedidos = list(PEDIDOS)
    if esperada:
        pedidos.append(
            (
                {"id": 3, "command": "version"},
                lambda r: r.get("ok") is True and r["result"].get("version") == esperada,
            )
        )
    for pedido, ok in pedidos:
        with tempfile.TemporaryDirectory() as home:
            entorno = dict(os.environ, FUNSHI_HOME=home)
            proc = subprocess.run(
                comando,
                input=(json.dumps(pedido) + "\n").encode("utf-8"),
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                env=entorno,
                cwd=home,
                timeout=300,
            )
        crudo = proc.stdout
        salida = crudo.decode("utf-8", errors="replace")
        primera = salida.split("\n")[0] if salida else ""
        print(f"> {json.dumps(pedido)}")
        print(f"< {primera}")
        print(f"  codigo de salida {proc.returncode}")
        problemas = []
        try:
            # FunshiEngineAssets (nlohmann::json) rechaza una linea que no es UTF-8.
            crudo.decode("utf-8")
        except UnicodeDecodeError as e:
            problemas.append(f"stdout no es UTF-8 valido ({e})")
        if b"\r" in crudo:
            problemas.append("las respuestas tienen que terminar en \\n, sin \\r")
        for problema in problemas:
            print(f"::error::Pedido {pedido['id']}: {problema}")
        try:
            respuesta = json.loads(primera)
            bien = ok(respuesta) and proc.returncode == 0 and not problemas
        except (ValueError, KeyError, TypeError):
            bien = False
        if not bien:
            fallos += 1
            print("  FALLO. stdout completo:\n" + salida, file=sys.stderr)
            print("  stderr:\n" + proc.stderr.decode("utf-8", errors="replace"), file=sys.stderr)
    return 1 if fallos else 0


if __name__ == "__main__":
    sys.exit(main())
