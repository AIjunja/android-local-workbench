package dev.mobileworkbench.engine

import java.io.File

enum class EngineKind {
    INSTALL_RUNTIME, INSTALL_CLI, STATUS, LOGOUT, TEST, CHAT, PYTHON, NODE,
    VITE, PYTHON_SERVER, NPM_INSTALL, GIT_DIFF, GIT_STATUS
}

enum class EventType { STATUS, TEXT, SESSION, RESULT, ERROR, TOOL, FILE, LOG, URL }

data class EngineRequest(
    val kind: EngineKind,
    val project: File? = null,
    val prompt: String = "",
    val sessionId: String? = null,
    val model: String = "sonnet",
    val image: ByteArray? = null,
    val checkSyntax: Boolean = false
)

data class EngineEvent(val type: EventType, val text: String)
data class Approval(val tool: String, val detail: String)

interface AgentEngine {
    suspend fun run(
        request: EngineRequest,
        emit: suspend (EngineEvent) -> Unit,
        approve: suspend (Approval) -> Boolean
    )
    fun stop()
}
