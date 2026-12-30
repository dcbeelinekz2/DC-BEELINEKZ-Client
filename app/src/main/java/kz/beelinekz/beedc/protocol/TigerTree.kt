package kz.beelinekz.beedc.protocol

import org.bouncycastle.crypto.digests.TigerDigest
import java.io.InputStream

/**
 * Tiger Tree Hash (THEX, 1024-byte leaves) — the file identifier used by every DC client.
 */
object TigerTree {
    private const val LEAF_SIZE = 1024
    private const val HASH_SIZE = 24

    /** Plain Tiger/192, used for ADC PID → CID. */
    fun tiger(data: ByteArray): ByteArray = digest(TigerDigest(), null, data, data.size)

    /** Base32 TTH of the whole stream. [onChunk] is called while reading and may throw to abort. */
    fun hash(input: InputStream, onChunk: (Int) -> Unit = {}): String {
        val tiger = TigerDigest()
        // stack[i] = root of a finished subtree covering leafCounts[i] leaves
        val stack = ArrayList<ByteArray>(64)
        val leafCounts = ArrayList<Long>(64)
        val leaf = ByteArray(LEAF_SIZE)
        var first = true

        while (true) {
            var filled = 0
            while (filled < LEAF_SIZE) {
                val read = input.read(leaf, filled, LEAF_SIZE - filled)
                if (read < 0) break
                filled += read
            }
            if (filled == 0 && !first) break
            first = false

            var node = digest(tiger, 0, leaf, filled)
            var leaves = 1L
            while (leafCounts.isNotEmpty() && leafCounts.last() == leaves) {
                node = combine(tiger, stack.removeAt(stack.lastIndex), node)
                leaves += leafCounts.removeAt(leafCounts.lastIndex)
            }
            stack.add(node)
            leafCounts.add(leaves)
            onChunk(filled)
            if (filled < LEAF_SIZE) break
        }

        var root = stack.removeAt(stack.lastIndex)
        while (stack.isNotEmpty()) root = combine(tiger, stack.removeAt(stack.lastIndex), root)
        return AdcProtocol.toBase32(root)
    }

    private fun combine(tiger: TigerDigest, left: ByteArray, right: ByteArray): ByteArray =
        digest(tiger, 1, left + right, HASH_SIZE * 2)

    private fun digest(tiger: TigerDigest, prefix: Int?, data: ByteArray, length: Int): ByteArray {
        if (prefix != null) tiger.update(prefix.toByte())
        tiger.update(data, 0, length)
        return ByteArray(HASH_SIZE).also { tiger.doFinal(it, 0) }
    }
}
