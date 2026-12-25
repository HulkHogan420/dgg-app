package local.dgg.app

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Takes an animated PNG apart, because Android only shows the first picture of one. */
class Apng(val width: Int, val height: Int, val parts: List<Part>) {
    /** One picture as an ordinary PNG, where it goes, how long it stays, and what happens to it after. */
    class Part(val png: ByteArray, val x: Int, val y: Int, val width: Int, val height: Int, val millis: Int, val after: Int, val over: Boolean)

    companion object {
        /** What happens to a picture before the next one. */
        const val KEEP = 0
        const val CLEAR = 1
        const val UNDO = 2
        private const val MOST_PARTS = 300
        private const val MOST_DOTS = 12_000_000L
        private val start = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        /** Null if it isn't an animated PNG, or is damaged. */
        fun read(file: ByteArray): Apng? {
            if (file.size < 33 || !file.copyOf(8).contentEquals(start)) return null
            val data = ByteBuffer.wrap(file)
            val shared = ByteArrayOutputStream()
            val parts = ArrayList<Part>()
            var header: ByteArray? = null
            var control: ByteBuffer? = null
            var animated = false
            val picture = ByteArrayOutputStream()

            // True if it may go on.
            fun finish(): Boolean {
                val about = control ?: return true
                control = null
                val head = header ?: return false
                if (picture.size() == 0) return false
                val w = about.getInt(4)
                val h = about.getInt(8)
                val x = about.getInt(12)
                val y = about.getInt(16)
                val full = ByteBuffer.wrap(head)
                if (w < 1 || h < 1 || x < 0 || y < 0 || x.toLong() + w > full.getInt(0) || y.toLong() + h > full.getInt(4)) return false
                val one = ByteArrayOutputStream()
                one.write(start)
                one.chunk("IHDR", head.copyOf().also { ByteBuffer.wrap(it).putInt(w).putInt(h) })
                one.write(shared.toByteArray())
                one.chunk("IDAT", picture.toByteArray())
                one.chunk("IEND", ByteArray(0))
                picture.reset()
                val top = about.getShort(20).toInt() and 0xFFFF
                val under = (about.getShort(22).toInt() and 0xFFFF).let { if (it == 0) 100 else it }
                val millis = (top * 1000 / under).let { if (it < 10) 100 else it }
                parts += Part(one.toByteArray(), x, y, w, h, millis, about.get(24).toInt(), about.get(25).toInt() == 1)
                return true
            }

            var at = 8
            while (at + 12 <= file.size) {
                val size = data.getInt(at)
                if (size < 0 || size > file.size - at - 12) break
                val from = at + 8
                when (String(file, at + 4, 4, Charsets.ISO_8859_1)) {
                    "IHDR" -> {
                        if (size != 13) return null
                        header = file.copyOfRange(from, from + size)
                    }
                    "acTL" -> animated = true
                    "PLTE", "tRNS" -> shared.write(file, at, size + 12)
                    "fcTL" -> {
                        if (size != 26 || !finish()) return null
                        if (parts.size >= MOST_PARTS) return null
                        control = ByteBuffer.wrap(file.copyOfRange(from, from + size))
                    }
                    // Without times before it, this is only a stand-in for apps that can't play the rest.
                    "IDAT" -> if (control != null) picture.write(file, from, size)
                    "fdAT" -> if (control != null && size > 4) picture.write(file, from + 4, size - 4)
                    "IEND" -> break
                }
                at += size + 12
            }
            val full = ByteBuffer.wrap(header ?: return null)
            val width = full.getInt(0)
            val height = full.getInt(4)
            if (!animated || !finish() || parts.size < 2 || width.toLong() * height * parts.size > MOST_DOTS) return null
            return Apng(width, height, parts)
        }

        private fun ByteArrayOutputStream.chunk(name: String, body: ByteArray) {
            val type = name.toByteArray(Charsets.ISO_8859_1)
            val sum = CRC32().apply { update(type); update(body) }
            write(ByteBuffer.allocate(4).putInt(body.size).array())
            write(type)
            write(body)
            write(ByteBuffer.allocate(4).putInt(sum.value.toInt()).array())
        }
    }
}
