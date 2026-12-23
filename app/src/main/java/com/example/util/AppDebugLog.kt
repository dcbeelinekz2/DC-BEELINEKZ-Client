package com.example.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class DebugLevel(val label: String) {
    INFO("Инфо"),
    WARN("Предупр."),
    ERROR("Ошибка"),
    CRASH("Сбой")
}

data class DebugLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val level: DebugLevel,
    val tag: String,
    val message: String,
    val details: String? = null
)

/**
 * In-app diagnostic ring buffer capturing protocol, transfer, parser, and crash errors.
 */
object AppDebugLog {
    private const val MAX_ENTRIES = 400
    private val idGen = AtomicLong(1L)
    private var crashHandlerInstalled = false

    private val _entries = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val entries: StateFlow<List<DebugLogEntry>> = _entries.asStateFlow()

    @Volatile
    var isDebugEnabled: Boolean = false

    fun info(tag: String, message: String, details: String? = null) {
        if (!isDebugEnabled) return
        append(DebugLevel.INFO, tag, message, details)
    }

    fun warn(tag: String, message: String, details: String? = null) {
        append(DebugLevel.WARN, tag, message, details)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null, details: String? = null) {
        val stack = throwable?.let { stackTraceOf(it) }
        val combinedDetails = listOfNotNull(details, stack).joinToString("\n").ifBlank { null }
        append(DebugLevel.ERROR, tag, message, combinedDetails)
    }

    fun crash(tag: String, throwable: Throwable) {
        append(
            DebugLevel.CRASH,
            tag,
            throwable.message?.ifBlank { throwable.javaClass.simpleName } ?: throwable.javaClass.simpleName,
            stackTraceOf(throwable)
        )
    }

    fun clear() {
        _entries.value = emptyList()
    }

    fun exportText(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
        val snapshot = _entries.value
        if (snapshot.isEmpty()) return "BeeDC Debug Log is empty."
        return buildString(snapshot.size * 120) {
            appendLine("=== BeeDC Debug Report (${snapshot.size} entries) ===")
            snapshot.forEach { entry ->
                append("[")
                append(fmt.format(Date(entry.timestampMillis)))
                append("] [")
                append(entry.level.name)
                append("] [")
                append(entry.tag)
                append("] ")
                appendLine(entry.message)
                if (!entry.details.isNullOrBlank()) {
                    appendLine(entry.details)
                }
            }
        }
    }

    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                crash("Uncaught/${thread.name}", throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun append(level: DebugLevel, tag: String, message: String, details: String?) {
        val entry = DebugLogEntry(
            id = idGen.getAndIncrement(),
            timestampMillis = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message,
            details = details
        )
        _entries.update { current ->
            val next = listOf(entry) + current
            if (next.size > MAX_ENTRIES) next.take(MAX_ENTRIES) else next
        }
    }

    private fun stackTraceOf(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString().take(2500)
    }
}
