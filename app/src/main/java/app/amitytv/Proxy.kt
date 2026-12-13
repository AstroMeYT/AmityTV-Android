package app.amitytv

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.SequenceInputStream
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * CORS workaround. The page asks its own origin for /proxy?url=<target>&rw=1; this fetches the
 * target natively (no CORS in native code) and hands the bytes back as if the page's own server
 * had sent them. Same contract as the desktop amitytv.py proxy.
 * rw=1 rewrites HLS playlists so every segment also goes through this proxy.
 */
object Proxy {
    private const val UA = "VLC/3.0.20 LibVLC/3.0.20" // many IPTV panels reject unknown agents

    // IPTV hosts often have broken certificates, so (like amitytv.py) certificates are not verified.
    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private val client: OkHttpClient by lazy {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val cors = mapOf("Access-Control-Allow-Origin" to "*")

    fun text(code: Int, msg: String) = WebResourceResponse(
        "text/plain", "utf-8", code, if (code == 200) "OK" else "Error", cors,
        ByteArrayInputStream(msg.toByteArray())
    )

    fun handle(req: WebResourceRequest): WebResourceResponse {
        val target = req.url.getQueryParameter("url") ?: return text(400, "bad url")
        val rw = req.url.getQueryParameter("rw") == "1"
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) return text(400, "bad url")

        val resp = try {
            val b = Request.Builder().url(target).header("User-Agent", UA).header("Accept", "*/*")
            req.requestHeaders["Range"]?.let { b.header("Range", it) }
            client.newCall(b.build()).execute()
        } catch (e: Exception) {
            return text(502, "Upstream error: ${e.message}")
        }
        val body = resp.body ?: return text(502, "empty response")
        val stream = body.byteStream()

        var head = ByteArray(0)
        if (rw) {
            val buf = ByteArray(8192)
            val n = try { stream.read(buf) } catch (e: Exception) { -1 }
            if (n > 0) head = buf.copyOf(n)
        }
        val headText = String(head, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        if (rw && headText.startsWith("#EXTM3U")) {
            val rest = try { stream.readBytes() } catch (e: Exception) { ByteArray(0) }
            try { stream.close() } catch (e: Exception) {}
            val out = rewrite(String(head + rest, Charsets.UTF_8), resp.request.url).toByteArray(Charsets.UTF_8)
            return WebResourceResponse(
                "application/vnd.apple.mpegurl", "utf-8", 200, "OK",
                cors + mapOf("Cache-Control" to "no-cache"), ByteArrayInputStream(out)
            )
        }

        var code = resp.code
        if (code < 200 || code in 300..399) code = 502
        val ct = resp.header("Content-Type") ?: "application/octet-stream"
        val mime = ct.substringBefore(';').trim().ifEmpty { "application/octet-stream" }
        val enc = Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1)
        val hdr = HashMap<String, String>(cors)
        for (k in listOf("Content-Length", "Content-Range", "Accept-Ranges")) resp.header(k)?.let { hdr[k] = it }
        val input = if (head.isNotEmpty()) SequenceInputStream(ByteArrayInputStream(head), stream) else stream
        return WebResourceResponse(mime, enc, code, resp.message.ifEmpty { "OK" }, hdr, input)
    }

    private fun px(u: String) = "/proxy?rw=1&url=" + URLEncoder.encode(u, "UTF-8")
    private val uriAttr = Regex("URI=\"([^\"]*)\"")

    private fun rewrite(text: String, base: HttpUrl): String =
        text.lineSequence().joinToString("\n") { ln ->
            val s = ln.trim()
            when {
                s.isEmpty() -> ln
                s.startsWith("#") -> uriAttr.replace(ln) { m ->
                    "URI=\"" + px(base.resolve(m.groupValues[1])?.toString() ?: m.groupValues[1]) + "\""
                }
                else -> px(base.resolve(s)?.toString() ?: s)
            }
        } + "\n"
}
