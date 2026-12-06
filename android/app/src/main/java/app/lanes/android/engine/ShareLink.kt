package app.lanes.android.engine

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** One server parsed from a share link: a display name and its sing-box outbound (without the tag). */
data class Exit(val id: String, val name: String, val outbound: JSONObject)

/**
 * Parses the share links Lanes takes on macOS: vless://, trojan://, ss://, hysteria2:// (hy2://). Same field mapping as
 * Engine/ShareLink.swift, so a subscription gives the same servers on every device.
 */
object ShareLink {
    fun parse(link: String): Exit? = runCatching {
        val s = link.trim()
        when (s.substringBefore("://").lowercase()) {
            "vless" -> vless(URI(s))
            "trojan" -> trojan(URI(s))
            "ss" -> shadowsocks(s)
            "hysteria2", "hy2" -> hysteria2(URI(s))
            else -> null
        }
    }.getOrNull()?.takeIf(::valid)

    /** A server needs a host, a real port and its credential; anything less is a broken line, not a server. */
    private fun valid(e: Exit): Boolean {
        val o = e.outbound
        if (o.optString("server").isBlank() || o.optInt("server_port", 0) !in 1..65535) return false
        return when (o.getString("type")) {
            "vless" -> o.optString("uuid").isNotBlank()
            "trojan", "hysteria2", "shadowsocks" -> o.optString("password").isNotBlank()
            else -> true
        }
    }

    /** A subscription body: plain lines or base64 of lines. Unknown lines are skipped. */
    fun parseSubscription(body: String): List<Exit> {
        val text = if (body.contains("://")) body else runCatching { String(b64(body.trim())) }.getOrDefault(body)
        return text.lines().mapNotNull { parse(it) }
    }

    private fun query(u: URI): Map<String, String> = (u.rawQuery ?: "").split("&").filter { it.contains("=") }
        .associate { val (k, v) = it.split("=", limit = 2); k to dec(v) }

    private fun dec(v: String) = URLDecoder.decode(v, "UTF-8")
    private fun name(u: URI, fallback: String) = u.rawFragment?.let(::dec)?.takeIf { it.isNotBlank() } ?: fallback
    private fun b64(s: String): ByteArray {
        val t = s.replace('-', '+').replace('_', '/').let { it + "=".repeat((4 - it.length % 4) % 4) }
        return Base64.getDecoder().decode(t)
    }

    private fun tls(q: Map<String, String>, host: String): JSONObject? {
        val sec = q["security"] ?: return null
        if (sec != "tls" && sec != "reality") return null
        val t = JSONObject().put("enabled", true).put("server_name", q["sni"] ?: q["peer"] ?: host)
        q["fp"]?.let { t.put("utls", JSONObject().put("enabled", true).put("fingerprint", it)) }
        q["alpn"]?.let { a -> t.put("alpn", org.json.JSONArray(a.split(","))) }
        if (q["allowInsecure"] == "1" || q["insecure"] == "1") t.put("insecure", true)
        if (sec == "reality") {
            t.put("reality", JSONObject().put("enabled", true).put("public_key", q["pbk"] ?: "").put("short_id", q["sid"] ?: ""))
            if (!t.has("utls")) t.put("utls", JSONObject().put("enabled", true).put("fingerprint", "chrome"))
        }
        return t
    }

    private fun transport(q: Map<String, String>): JSONObject? = when (q["type"]) {
        "ws" -> JSONObject().put("type", "ws").put("path", q["path"] ?: "/").apply {
            q["host"]?.let { put("headers", JSONObject().put("Host", it)) }
        }
        "grpc" -> JSONObject().put("type", "grpc").put("service_name", q["serviceName"] ?: "")
        "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("path", q["path"] ?: "/").apply { q["host"]?.let { put("host", it) } }
        "http", "h2" -> JSONObject().put("type", "http").put("path", q["path"] ?: "/")
        else -> null
    }

    private fun vless(u: URI): Exit {
        val q = query(u)
        val o = JSONObject().put("type", "vless").put("server", u.host).put("server_port", u.port).put("uuid", u.userInfo)
        q["flow"]?.takeIf { it.isNotBlank() }?.let { o.put("flow", it) }
        tls(q, u.host)?.let { o.put("tls", it) }
        transport(q)?.let { o.put("transport", it) }
        return Exit(id(u.host, u.port), name(u, u.host), o)
    }

    private fun trojan(u: URI): Exit {
        val q = query(u).toMutableMap()
        if (q["security"] == null) q["security"] = "tls"
        val o = JSONObject().put("type", "trojan").put("server", u.host).put("server_port", u.port).put("password", dec(u.rawUserInfo))
        tls(q, u.host)?.let { o.put("tls", it) }
        transport(q)?.let { o.put("transport", it) }
        return Exit(id(u.host, u.port), name(u, u.host), o)
    }

    private fun hysteria2(u: URI): Exit {
        val q = query(u)
        val t = JSONObject().put("enabled", true).put("server_name", q["sni"] ?: u.host)
        if (q["insecure"] == "1") t.put("insecure", true)
        val o = JSONObject().put("type", "hysteria2").put("server", u.host).put("server_port", u.port)
            .put("password", dec(u.rawUserInfo ?: "")).put("tls", t)
        q["obfs"]?.let { o.put("obfs", JSONObject().put("type", it).put("password", q["obfs-password"] ?: "")) }
        return Exit(id(u.host, u.port), name(u, u.host), o)
    }

    /** ss://base64(method:password)@host:port#name, or the older ss://base64(method:password@host:port)#name. */
    private fun shadowsocks(s: String): Exit? {
        val body = s.removePrefix("ss://").substringBefore("#")
        val nm = s.substringAfter("#", "").let(::dec)
        val (cred, hostPort) = if (body.contains("@")) {
            val c = body.substringBefore("@")
            (if (c.contains(":")) dec(c) else String(b64(c))) to body.substringAfter("@").substringBefore("?").substringBefore("/")
        } else {
            val d = String(b64(body)); d.substringBeforeLast("@") to d.substringAfterLast("@")
        }
        val host = hostPort.substringBeforeLast(":").trim('[', ']')
        val port = hostPort.substringAfterLast(":").toIntOrNull() ?: return null
        val o = JSONObject().put("type", "shadowsocks").put("server", host).put("server_port", port)
            .put("method", cred.substringBefore(":")).put("password", cred.substringAfter(":"))
        return Exit(id(host, port), nm.ifBlank { host }, o)
    }

    private fun id(host: String, port: Int) = "$host:$port"
}
