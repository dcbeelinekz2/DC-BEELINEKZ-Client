package kz.beelinekz.beedc.protocol

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.Charset

/** Command framing for a client-to-client socket. NMDC uses `|`, ADC uses `\n`. */
class PeerWire(
    private val socket: Socket,
    val input: InputStream,
    val output: OutputStream
) {
    var delimiter: Char = '|'
    var charset: Charset = Charsets.UTF_8

    /** Next command without the delimiter, or null when the peer closed the connection. */
    fun read(): String? {
        val buffer = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return null
            if (b == delimiter.code) {
                val command = ChatCharset.decode(buffer.toByteArray())
                trace("<", command)
                return command
            }
            if (buffer.size() >= MAX_COMMAND_BYTES) throw PeerException("Слишком длинная команда пира")
            buffer.write(b)
        }
    }

    fun send(command: String, charset: Charset = this.charset) {
        trace(">", command)
        output.write((command + delimiter).toByteArray(charset))
        output.flush()
    }

    private fun trace(direction: String, command: String) {
        // The key answering a lock is binary noise.
        if (!command.startsWith("\$Key ")) Trace.log("C2C ${socket.port} $direction $command")
    }

    fun close() {
        runCatching { socket.close() }
    }

    private companion object {
        const val MAX_COMMAND_BYTES = 16 * 1024
    }
}

/** A transfer error. [retryable] errors are repeated automatically by the queue. */
class PeerException(message: String, val retryable: Boolean = true) : Exception(message)

/** NMDC `$ADCGET` arguments escape spaces and backslashes. */
object NmdcEscape {
    fun escape(raw: String): String = raw.replace("\\", "\\\\").replace(" ", "\\ ")

    /** Splits on unescaped spaces and removes the escaping. */
    fun split(line: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && i + 1 < line.length -> {
                    val next = line[++i]
                    current.append(if (next == 's') ' ' else next)
                }
                c == ' ' -> {
                    tokens.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        tokens.add(current.toString())
        return tokens
    }
}
