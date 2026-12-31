package kz.beelinekz.beedc.util

import android.content.Context
import android.os.Build
import kz.beelinekz.beedc.protocol.Trace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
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
    val lastSeenMillis: Long = timestampMillis,
    val level: DebugLevel,
    val tag: String,
    val message: String,
    val details: String? = null,
    val threadName: String = Thread.currentThread().name,
    val exceptionClass: String? = null,
    val causeChain: List<String> = emptyList(),
    val context: Map<String, String> = emptyMap(),
    val occurrences: Int = 1,
    val fingerprint: String = ""
) {
    val isErrorOrCrash: Boolean
        get() = level == DebugLevel.ERROR || level == DebugLevel.CRASH
}

/**
 * In-app diagnostic ring buffer capturing protocol, transfer, parser, and crash errors
 * with structured metadata, cause chains, deduplication counters, and persistent crash backup.
 */
object AppDebugLog {
    private const val MAX_ENTRIES = 400
    // Share sheets reject very large texts.
    private const val MAX_TRACE_CHARS = 60_000
    private const val MAX_CAUSE_DEPTH = 5
    private const val MAX_STACK_CHARS = 4000
    private const val CRASH_FILE_NAME = "last_crash.txt"

    private val idGen = AtomicLong(1L)
    private var crashHandlerInstalled = false

    @Volatile
    private var crashFile: File? = null

    @Volatile
    private var appVersionLabel: String = "unknown"

    @Volatile
    private var runtimeSnapshotProvider: (() -> Map<String, String>)? = null

    private val _entries = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val entries: StateFlow<List<DebugLogEntry>> = _entries.asStateFlow()

    @Volatile
    var isDebugEnabled: Boolean = false

    @Volatile
    private var trace: TraceFile? = null

    /**
     * Configures persistent crash capture and runtime environment metadata for diagnostic reports.
     */
    fun initRuntimeDiagnostics(
        context: Context,
        versionName: String,
        versionCode: Int,
        snapshotProvider: () -> Map<String, String>
    ) {
        appVersionLabel = "$versionName ($versionCode)"
        runtimeSnapshotProvider = snapshotProvider
        val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
        crashFile = file
        val traceFile = TraceFile(File(context.applicationContext.filesDir, "trace.log"))
        trace = traceFile
        Trace.sink = traceFile::append
        Trace.log("--- BeeDC $appVersionLabel запущен ---")
        restorePreviousCrashIfAny(file)
    }

    private fun restorePreviousCrashIfAny(file: File) {
        runCatching {
            if (!file.exists() || file.length() == 0L) return
            val raw = file.readText(Charsets.UTF_8).trim()
            if (raw.isNotEmpty()) {
                val firstLine = raw.lineSequence().firstOrNull()?.take(200) ?: "Previous crash"
                append(
                    level = DebugLevel.CRASH,
                    tag = "PreviousCrash",
                    message = firstLine,
                    details = raw.take(MAX_STACK_CHARS),
                    exceptionClass = "SavedCrashReport",
                    causeChain = emptyList(),
                    context = mapOf("source" to CRASH_FILE_NAME)
                )
            }
            file.delete()
        }
    }

    fun info(
        tag: String,
        message: String,
        details: String? = null,
        context: Map<String, String> = emptyMap()
    ) {
        if (!isDebugEnabled) return
        append(DebugLevel.INFO, tag, message, details, context = context)
    }

    fun warn(
        tag: String,
        message: String,
        details: String? = null,
        context: Map<String, String> = emptyMap()
    ) {
        append(DebugLevel.WARN, tag, message, details, context = context)
    }

    fun error(
        tag: String,
        message: String,
        throwable: Throwable? = null,
        details: String? = null,
        context: Map<String, String> = emptyMap()
    ) {
        val stack = throwable?.let(::stackTraceOf)
        val combinedDetails = listOfNotNull(details?.takeIf { it.isNotBlank() }, stack)
            .joinToString("\n\n")
            .ifBlank { null }
        append(
            level = DebugLevel.ERROR,
            tag = tag,
            message = message,
            details = combinedDetails,
            exceptionClass = throwable?.javaClass?.name,
            causeChain = throwable?.let(::extractCauseChain).orEmpty(),
            context = context
        )
    }

    fun crash(
        tag: String,
        throwable: Throwable,
        context: Map<String, String> = emptyMap()
    ) {
        val msg = throwable.message?.ifBlank { throwable.javaClass.simpleName }
            ?: throwable.javaClass.simpleName
        append(
            level = DebugLevel.CRASH,
            tag = tag,
            message = msg,
            details = stackTraceOf(throwable),
            exceptionClass = throwable.javaClass.name,
            causeChain = extractCauseChain(throwable),
            context = context
        )
    }

    fun clear() {
        _entries.value = emptyList()
        trace?.clear()
        runCatching { crashFile?.delete() }
    }

    fun exportEntry(entry: DebugLogEntry): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
        return buildString {
            appendLine("### [${entry.level.name}] [${entry.tag}] ${entry.message}")
            appendLine("- time: ${fmt.format(Date(entry.timestampMillis))}")
            if (entry.occurrences > 1) {
                appendLine("- occurrences: ${entry.occurrences} (last: ${fmt.format(Date(entry.lastSeenMillis))})")
            }
            appendLine("- thread: ${entry.threadName}")
            if (!entry.exceptionClass.isNullOrBlank()) {
                appendLine("- exception: ${entry.exceptionClass}")
            }
            if (entry.context.isNotEmpty()) {
                appendLine("- context: ${entry.context.entries.joinToString(", ") { "${it.key}=${it.value}" }}")
            }
            if (entry.causeChain.isNotEmpty()) {
                appendLine("- causes:")
                entry.causeChain.forEachIndexed { idx, cause ->
                    appendLine("  ${idx + 1}. $cause")
                }
            }
            if (!entry.details.isNullOrBlank()) {
                appendLine("```")
                appendLine(entry.details.trimEnd())
                appendLine("```")
            }
        }.trimEnd()
    }

    /**
     * Generates a structured diagnostic report readable by both engineers and automated analysis.
     */
    fun exportText(errorsOnly: Boolean = false): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
        val all = _entries.value
        val selected = if (errorsOnly) all.filter { it.isErrorOrCrash } else all
        val totalErrors = all.count { it.isErrorOrCrash }
        val totalWarns = all.count { it.level == DebugLevel.WARN }

        return buildString(selected.size * 220 + 512) {
            appendLine("=== BeeDC Diagnostic Report ===")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("App: BeeDC $appVersionLabel")
            appendLine("Device: ${safeBuildInfo()}")
            appendLine("DebugInfoLogging: $isDebugEnabled")
            val snap = runCatching { runtimeSnapshotProvider?.invoke() }.getOrNull().orEmpty()
            if (snap.isNotEmpty()) {
                appendLine("Runtime: ${snap.entries.joinToString(" | ") { "${it.key}=${it.value}" }}")
            }
            appendLine("Counts: errors/crashes=$totalErrors, warnings=$totalWarns, total=${all.size}, exported=${selected.size}, errorsOnly=$errorsOnly")
            appendLine()
            trace?.read()?.takeLast(MAX_TRACE_CHARS)?.takeIf { it.isNotBlank() }?.let {
                appendLine("--- Trace ---")
                appendLine(it)
            }

            if (selected.isEmpty()) {
                appendLine(if (errorsOnly) "No errors or crashes recorded." else "BeeDC Debug Log is empty.")
                return@buildString
            }

            val errorEntries = selected.filter { it.isErrorOrCrash }
            if (errorEntries.isNotEmpty()) {
                appendLine("--- Error Summary (grouped) ---")
                errorEntries
                    .groupBy { it.fingerprint.ifBlank { "${it.tag}|${it.exceptionClass}|${it.message}" } }
                    .entries
                    .sortedByDescending { (_, group) -> group.sumOf { it.occurrences } }
                    .forEach { (_, group) ->
                        val sample = group.first()
                        val count = group.sumOf { it.occurrences }
                        val exc = sample.exceptionClass?.substringAfterLast('.')?.let { "$it: " }.orEmpty()
                        appendLine("- [x$count] [${sample.tag}] $exc${sample.message}")
                    }
                appendLine()
            }

            appendLine("--- Detailed Entries (newest first) ---")
            selected.forEach { entry ->
                appendLine(exportEntry(entry))
                appendLine()
            }
        }.trimEnd()
    }

    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val contextMap = mapOf("thread" to thread.name, "daemon" to thread.isDaemon.toString())
                crash("Uncaught/${thread.name}", throwable, context = contextMap)
                val target = crashFile
                if (target != null) {
                    val report = buildString {
                        appendLine("${throwable.javaClass.name}: ${throwable.message.orEmpty()}")
                        appendLine("Thread: ${thread.name} | App: $appVersionLabel | ${safeBuildInfo()}")
                        val causes = extractCauseChain(throwable)
                        if (causes.isNotEmpty()) {
                            appendLine("Causes: ${causes.joinToString(" -> ")}")
                        }
                        appendLine(stackTraceOf(throwable))
                    }
                    target.writeText(report, Charsets.UTF_8)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun append(
        level: DebugLevel,
        tag: String,
        message: String,
        details: String? = null,
        exceptionClass: String? = null,
        causeChain: List<String> = emptyList(),
        context: Map<String, String> = emptyMap()
    ) {
        val now = System.currentTimeMillis()
        val normalizedMsg = message.trim()
        if (level != DebugLevel.INFO) Trace.log("${level.name} [$tag] $normalizedMsg")
        val fp = "${level.name}|$tag|${exceptionClass.orEmpty()}|${normalizedMsg.take(180)}"
        val threadName = Thread.currentThread().name

        _entries.update { current ->
            val existingIdx = current.indexOfFirst { it.fingerprint == fp && it.context == context }
            if (existingIdx >= 0 && level != DebugLevel.CRASH) {
                val existing = current[existingIdx]
                val updated = existing.copy(
                    lastSeenMillis = now,
                    occurrences = existing.occurrences + 1,
                    threadName = threadName,
                    details = details?.takeIf { it.isNotBlank() } ?: existing.details
                )
                val reordered = ArrayList<DebugLogEntry>(current.size)
                reordered.add(updated)
                for (i in current.indices) {
                    if (i != existingIdx) reordered.add(current[i])
                }
                reordered
            } else {
                val entry = DebugLogEntry(
                    id = idGen.getAndIncrement(),
                    timestampMillis = now,
                    lastSeenMillis = now,
                    level = level,
                    tag = tag,
                    message = normalizedMsg,
                    details = details,
                    threadName = threadName,
                    exceptionClass = exceptionClass,
                    causeChain = causeChain,
                    context = context,
                    occurrences = 1,
                    fingerprint = fp
                )
                val next = ArrayList<DebugLogEntry>(minOf(current.size + 1, MAX_ENTRIES))
                next.add(entry)
                val copyLimit = minOf(current.size, MAX_ENTRIES - 1)
                for (i in 0 until copyLimit) {
                    next.add(current[i])
                }
                next
            }
        }
    }

    private fun extractCauseChain(t: Throwable): List<String> {
        val list = mutableListOf<String>()
        var cursor = t.cause
        var depth = 0
        while (cursor != null && depth < MAX_CAUSE_DEPTH) {
            val msg = cursor.message?.take(220).orEmpty()
            list.add(if (msg.isNotBlank()) "${cursor.javaClass.name}: $msg" else cursor.javaClass.name)
            if (cursor.cause === cursor) break
            cursor = cursor.cause
            depth++
        }
        return list
    }

    private fun stackTraceOf(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString().take(MAX_STACK_CHARS)
    }

    private fun safeBuildInfo(): String = runCatching {
        val abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank { "unknown" }
        "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()} | Android ${Build.VERSION.RELEASE.orEmpty()} (API ${Build.VERSION.SDK_INT}) | ABI $abi".trim()
    }.getOrDefault("JVM/Test Environment")
}
