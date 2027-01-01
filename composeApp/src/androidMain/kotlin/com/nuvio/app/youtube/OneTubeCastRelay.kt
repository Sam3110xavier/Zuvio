package com.nuvio.app.youtube

import android.util.Log
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Executors
import okhttp3.OkHttpClient
import okhttp3.Request

/** A single verified OneTube manifest, shared only for the lifetime of its Cast session. */
internal class OneTubeCastRelay {
    private val key = UUID.randomUUID().toString().replace("-", "")
    private val pool = Executors.newFixedThreadPool(6)
    private val streams = mutableListOf<String>()
    private val http = OkHttpClient()
    private var server: ServerSocket? = null
    private var manifest = byteArrayOf()
    private var closed = false
    private var userAgent: String? = null

    companion object {
        private const val TAG = "OneTubeCast"
    }

    fun share(bytes: ByteArray, agent: String?): String? {
        val address = lanAddress() ?: return null
        val socket = synchronized(this) {
            if (closed) return null
            ServerSocket(0, 16, address).also { server = it }
        }
        val base = "http://${address.hostAddress}:${socket.localPort}/c/$key"
        userAgent = agent
        manifest = castFriendly(bytes) { url ->
            streams += url
            "$base/s/${streams.lastIndex}"
        }.toByteArray()
        if (streams.isEmpty()) return null
        Thread({
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                runCatching { pool.execute { runCatching { handle(client) } } }
                    .onFailure { client.close() }
            }
        }, "onetube-cast").apply { isDaemon = true }.start()
        return "$base/m.mpd"
    }

    @Synchronized
    fun stop() {
        closed = true
        runCatching { server?.close() }
        http.dispatcher.cancelAll()
        pool.shutdownNow()
    }

    private fun lanAddress(): InetAddress? = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces()).asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedByDescending { it.name.startsWith("wlan") }
            .flatMap { Collections.list(it.inetAddresses).asSequence() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    }.getOrNull()

    /**
     * YouTube's manifest lists every picture and sound format it has (a hundred and more streams, in many codecs
     * and languages). Cast devices all play H.264 picture and AAC sound, so the copy sent to them keeps just
     * those (the picture up to 1080p, and one language of sound), and leaves out the captions. When a video has
     * no H.264 or no AAC, its other formats stay in.
     */
    private fun castFriendly(manifest: ByteArray, rewrite: (String) -> String): String = runCatching {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(java.io.ByteArrayInputStream(manifest))
        val period = doc.getElementsByTagName("Period").item(0) ?: return@runCatching String(manifest, Charsets.UTF_8)
        fun kids(n: org.w3c.dom.Node, name: String) = (0 until n.childNodes.length).map { n.childNodes.item(it) }.filter { it.nodeName == name }
        fun attr(n: org.w3c.dom.Node, a: String) = (n as? org.w3c.dom.Element)?.getAttribute(a).orEmpty()
        fun mime(set: org.w3c.dom.Node, rep: org.w3c.dom.Node) = attr(rep, "mimeType").ifBlank { attr(set, "mimeType") }
        fun codecs(set: org.w3c.dom.Node, rep: org.w3c.dom.Node) = attr(rep, "codecs").ifBlank { attr(set, "codecs") }
        val sets = kids(period, "AdaptationSet")
        val videoSets = sets.filter { s -> kids(s, "Representation").any { mime(s, it).startsWith("video") } }
        val audioSets = sets.filter { s -> kids(s, "Representation").any { mime(s, it).startsWith("audio") } }
        // Anything that isn't picture or sound (captions) goes.
        (sets - videoSets.toSet() - audioSets.toSet()).forEach { period.removeChild(it) }
        // Picture: H.264 up to 1080p.
        val avc = videoSets.flatMap { s -> kids(s, "Representation").map { s to it } }
            .filter { (s, r) -> codecs(s, r).startsWith("avc1") && (attr(r, "height").toIntOrNull() ?: 0) in 1..1080 }
        if (avc.isNotEmpty()) {
            val keep = avc.map { it.second }.toSet()
            videoSets.forEach { s -> kids(s, "Representation").filter { it !in keep }.forEach { s.removeChild(it) } }
        }
        videoSets.filter { kids(it, "Representation").isEmpty() }.forEach { period.removeChild(it) }
        // Sound: AAC, and one language (the first set, which YouTube lists as the original).
        val aac = audioSets.flatMap { s -> kids(s, "Representation").map { s to it } }.filter { (s, r) -> codecs(s, r).startsWith("mp4a") }
        // Which language: YouTube tags each sound track "original", "dubbed", "dubbed-auto" or "descriptive" in its language.
        val candidates = (aac.map { it.first }.distinct().ifEmpty { audioSets })
        fun isMain(set: org.w3c.dom.Node) = kids(set, "Role").any { attr(it, "value") == "main" }
        Log.i(TAG, "Sound tracks in the manifest: " + audioSets.joinToString { "'${attr(it, "lang")}'${if (isMain(it)) "*" else ""}" })
        val chosenSet = candidates.firstOrNull { isMain(it) } ?: candidates.firstOrNull()
        Log.i(TAG, "Sound track chosen: '${chosenSet?.let { attr(it, "lang") }}'")
        audioSets.filter { it != chosenSet }.forEach { period.removeChild(it) }
        if (chosenSet != null && aac.isNotEmpty()) {
            val keep = aac.filter { it.first == chosenSet }.map { it.second }.toSet()
            kids(chosenSet, "Representation").filter { it !in keep }.forEach { chosenSet.removeChild(it) }
        }
        // Every stream's address now points at this phone (read from the tree, so nothing depends on how it's written out).
        val bases = doc.getElementsByTagName("BaseURL")
        for (i in 0 until bases.length) {
            val node = bases.item(i)
            val address = node.textContent.trim()
            if (address.startsWith("http")) node.textContent = rewrite(address)
        }
        val out = java.io.StringWriter()
        javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(javax.xml.transform.dom.DOMSource(doc), javax.xml.transform.stream.StreamResult(out))
        Log.i(TAG, "Cast manifest: video=${kids(period, "AdaptationSet").sumOf { s -> kids(s, "Representation").count { mime(s, it).startsWith("video") } }} " +
            "audio=${kids(period, "AdaptationSet").sumOf { s -> kids(s, "Representation").count { mime(s, it).startsWith("audio") } }} (from ${sets.sumOf { kids(it, "Representation").size }})")
        out.toString()
    }.getOrElse {
        Log.w(TAG, "Couldn't simplify the manifest: ${it.message}")
        Regex("<BaseURL>(.*?)</BaseURL>").replace(String(manifest, Charsets.UTF_8)) { m -> "<BaseURL>" + rewrite(m.groupValues[1].replace("&amp;", "&")) + "</BaseURL>" }
    }

    private fun cors(h: StringBuilder) {
        h.append("Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
        h.append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n")
    }

    private fun simple(out: java.io.OutputStream, status: String, type: String? = null, body: ByteArray? = null) {
        val h = StringBuilder("HTTP/1.1 $status\r\n")
        cors(h)
        if (type != null) h.append("Content-Type: $type\r\n")
        h.append("Content-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n")
        out.write(h.toString().toByteArray())
        if (body != null) out.write(body)
        out.flush()
    }

    private fun handle(client: Socket) = client.use { c ->
        c.soTimeout = 15000
        val input = c.getInputStream().bufferedReader()
        val request = input.readLine().orEmpty()
        val headers = HashMap<String, String>()
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val out = c.getOutputStream()
        if (request.startsWith("OPTIONS ")) return@use simple(out, "204 No Content")
        val path = request.substringAfter(' ').substringBefore(' ')
        val head = request.startsWith("HEAD ")
        if (!path.startsWith("/c/$key/") || (!head && !request.startsWith("GET "))) {
            return@use simple(out, "404 Not Found")
        }
        if (path == "/c/$key/m.mpd") {
            return@use simple(out, "200 OK", "application/dash+xml", if (head) null else manifest)
        }
        val url = path.removePrefix("/c/$key/s/").toIntOrNull()?.let { streams.getOrNull(it) }
            ?: return@use simple(out, "404 Not Found")
        val req = Request.Builder().url(url).apply {
            userAgent?.let { header("User-Agent", it) }
            headers["range"]?.let { header("Range", it) }
            if (head) head()
        }.build()
        http.newCall(req).execute().use { r ->
            val h = StringBuilder("HTTP/1.1 ${r.code} ${r.message.ifBlank { "OK" }}\r\n")
            cors(h)
            r.header("Content-Type")?.let { h.append("Content-Type: $it\r\n") }
            val contentLength = r.header("Content-Length")
            contentLength?.let { h.append("Content-Length: $it\r\n") }
            for (name in listOf("Content-Range", "Accept-Ranges", "ETag", "Last-Modified")) {
                r.header(name)?.let { h.append("$name: $it\r\n") }
            }
            h.append("Connection: close\r\n\r\n")
            out.write(h.toString().toByteArray())
            if (!head) r.body?.byteStream()?.use { it.copyTo(out, 32 * 1024) }
            out.flush()
        }
    }
}
