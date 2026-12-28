package applet

/** A small QR encoder for short links: byte mode, versions 1 to 5, low error correction. */
internal object Qr {
    private val data = intArrayOf(19, 34, 55, 80, 108)
    private val spare = intArrayOf(7, 10, 15, 20, 26)
    private val exp = IntArray(512)
    private val log = IntArray(256)
    init {
        var x = 1
        for (i in 0 until 255) { exp[i] = x; log[x] = i; x = x shl 1; if (x > 255) x = x xor 0x11d }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    /** Dark squares by row, or null when the text is too long. */
    fun encode(text: String): Array<BooleanArray>? {
        val bytes = text.toByteArray()
        val version = data.indexOfFirst { bytes.size + 2 <= it }.takeIf { it >= 0 } ?: return null
        val bits = ArrayList<Boolean>()
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits.add(value shr i and 1 == 1) }
        put(4, 4)
        put(bytes.size, 8)
        bytes.forEach { put(it.toInt() and 255, 8) }
        put(0, minOf(4, data[version] * 8 - bits.size))
        while (bits.size % 8 != 0) bits.add(false)
        val words = bits.chunked(8).map { byte -> byte.fold(0) { sum, bit -> sum * 2 + if (bit) 1 else 0 } }.toMutableList()
        var pad = 0xec
        while (words.size < data[version]) { words.add(pad); pad = pad xor 0xfd }
        words += remainder(words, spare[version])
        return draw(version + 1, words)
    }

    private fun remainder(words: List<Int>, count: Int): List<Int> {
        var generator = intArrayOf(1)
        for (i in 0 until count) {
            val next = IntArray(generator.size + 1)
            generator.forEachIndexed { j, value ->
                next[j] = next[j] xor value
                if (value != 0) next[j + 1] = next[j + 1] xor exp[log[value] + i]
            }
            generator = next
        }
        val rest = IntArray(words.size + count)
        words.forEachIndexed { i, word -> rest[i] = word }
        for (i in words.indices) if (rest[i] != 0) {
            val lead = log[rest[i]]
            generator.forEachIndexed { j, value -> if (value != 0) rest[i + j] = rest[i + j] xor exp[log[value] + lead] }
        }
        return rest.drop(words.size)
    }

    private fun draw(version: Int, words: List<Int>): Array<BooleanArray> {
        val side = 17 + 4 * version
        val dark = Array(side) { BooleanArray(side) }
        val fixed = Array(side) { BooleanArray(side) }
        fun set(row: Int, column: Int, on: Boolean) {
            if (row in 0 until side && column in 0 until side) { dark[row][column] = on; fixed[row][column] = true }
        }
        for ((top, start) in listOf(0 to 0, 0 to side - 7, side - 7 to 0))
            for (r in -1..7) for (c in -1..7)
                set(top + r, start + c, r in 0..6 && c in 0..6 && (r == 0 || r == 6 || c == 0 || c == 6 || r in 2..4 && c in 2..4))
        for (i in 8 until side - 8) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        if (version > 1) for (r in -2..2) for (c in -2..2) set(side - 7 + r, side - 7 + c, maxOf(kotlin.math.abs(r), kotlin.math.abs(c)) != 1)
        // Low correction with mask 0, followed by its own check bits.
        val kind = 0b01000
        var rest = kind shl 10
        for (i in 14 downTo 10) if (rest shr i and 1 == 1) rest = rest xor (0b10100110111 shl (i - 10))
        val format = (kind shl 10 or rest) xor 0b101010000010010
        for (i in 0..14) {
            val on = format shr i and 1 == 1
            when { i < 6 -> set(i, 8, on); i < 8 -> set(i + 1, 8, on); i == 8 -> set(8, 7, on); else -> set(8, 14 - i, on) }
            if (i < 8) set(8, side - 1 - i, on) else set(side - 15 + i, 8, on)
        }
        set(side - 8, 8, true)
        var index = 0
        var column = side - 1
        var up = true
        while (column > 0) {
            if (column == 6) column--
            for (step in 0 until side) {
                val row = if (up) side - 1 - step else step
                for (c in column downTo column - 1) if (!fixed[row][c]) {
                    val bit = index < words.size * 8 && words[index / 8] shr (7 - index % 8) and 1 == 1
                    dark[row][c] = bit xor ((row + c) % 2 == 0)
                    index++
                }
            }
            up = !up
            column -= 2
        }
        return dark
    }
}
