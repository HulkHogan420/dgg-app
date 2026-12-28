package local.dgg.app

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder

/**
 * DGG on a PS5 in the same home. It lets this phone in once with a code from the TV, and gives it a secret with
 * which it can choose what plays there, and nothing else. All of these wait for the network.
 */
object Tv {
    private const val PORT = 8420
    private val sites = setOf("kick", "twitch", "youtube", "linkers", "angelthump")
    private val name = Regex("""[A-Za-z0-9_-]{1,64}""")
    private val numbers = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** [again] means the phone has to be connected with a code again. */
    class Trouble(message: String, val again: Boolean = false) : Exception(message)

    /** The site and the name there of what [hash] shows, or null if the PS5 can't play it. Empty is Destiny. */
    fun target(hash: String): Pair<String, String>? {
        if (hash.isEmpty()) return "kick" to "destiny"
        val site = hash.removePrefix("#").substringBefore('/').let { if (it == "youtube-live") "youtube" else it }
        val id = hash.substringAfter('/', "").substringBefore('?')
        return if (site in sites && name.matches(id)) site to id else null
    }

    /** What was typed as an address in the home, or null. The secret must never go anywhere else. */
    fun address(typed: String): String? {
        val text = typed.trim().removePrefix("http://").trimEnd('/').removeSuffix(":$PORT")
        if (!numbers.matches(text) || text.split('.').any { it.toInt() > 255 }) return null
        return text.takeIf { InetAddress.getByName(it).isSiteLocalAddress }
    }

    /** Gives the secret to keep. */
    fun connect(address: String, code: String): String {
        val (status, answer) = post(address, "/remote/pair", "code" to code.filter(Char::isDigit))
        if (status == 200 && Regex("[0-9a-f]{32}").matches(answer)) return answer
        throw Trouble(if (status == 403 && answer.isNotEmpty()) answer else old)
    }

    fun play(address: String, secret: String, site: String, id: String) {
        val (status, answer) = post(address, "/remote/play", "secret" to secret, "site" to site, "name" to id)
        if (status == 200) return
        throw Trouble(if (status == 401) "The PS5 doesn't know this phone any more. Connect it again." else if (status == 409) answer else old, status == 401)
    }

    private const val old = "DGG on the PS5 didn't understand. It may need a newer version."

    /** Android only lets apps use the web without a lock by asking for it everywhere, and this is only for the home. */
    private fun post(address: String, path: String, vararg form: Pair<String, String>): Pair<Int, String> {
        if (address(address) == null) throw Trouble("That isn't an address in your home.")
        val body = form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
        val answer = try {
            Socket().use { wire ->
                wire.connect(InetSocketAddress(address, PORT), 4000)
                wire.soTimeout = 5000
                wire.getOutputStream().write(
                    "POST $path HTTP/1.1\r\nHost: $address\r\nX-DGG: 1\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
                )
                // Anything longer isn't from DGG.
                val all = ByteArray(8192)
                var got = 0
                while (got < all.size) {
                    val more = wire.getInputStream().read(all, got, all.size - got)
                    if (more < 0) break
                    got += more
                }
                String(all, 0, got)
            }
        } catch (e: java.io.IOException) {
            throw Trouble("Can't reach the PS5. Check that DGG is open there, and that both are on the same Wi-Fi.")
        }
        val status = Regex("""HTTP/1\.\d (\d{3})""").matchAt(answer, 0)?.groupValues?.get(1)?.toInt() ?: throw Trouble(old)
        return status to answer.substringAfter("\r\n\r\n", "").take(200)
    }
}
