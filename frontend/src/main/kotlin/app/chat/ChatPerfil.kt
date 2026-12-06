package app.chat

import rag.perfil.Perfil

/** Nombre del asistente (para el saludo del chat vacío). El perfil en sí vive en el backend. */
internal fun ChatViewModel.nombreAsistente(): String = Perfil.NOMBRE
