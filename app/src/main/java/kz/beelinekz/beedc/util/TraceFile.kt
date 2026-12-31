package kz.beelinekz.beedc.util

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Keeps the latest trace lines on disk, so they survive restarts and crashes. */
class TraceFile(private val file: File) {
    private val writer = Executors.newSingleThreadExecutor()
    private val old = File(file.path + ".1")

    fun append(line: String) {
        val time = System.currentTimeMillis()
        writer.execute {
            runCatching {
                if (file.length() > MAX_BYTES) {
                    old.delete()
                    file.renameTo(old)
                }
                val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(time))
                file.appendText("$stamp ${line.take(MAX_LINE)}\n")
            }
        }
    }

    fun read(): String = runCatching {
        writer.submit<String> {
            listOf(old, file).filter { it.exists() }.joinToString("") { it.readText() }
        }.get()
    }.getOrDefault("")

    fun clear() {
        writer.execute {
            old.delete()
            file.delete()
        }
    }

    private companion object {
        const val MAX_BYTES = 150_000L
        const val MAX_LINE = 400
    }
}
