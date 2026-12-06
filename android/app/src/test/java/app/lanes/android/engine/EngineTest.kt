package app.lanes.android.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

// Fictional servers only (RFC 5737 addresses, example names).
class ShareLinkTest {
    @Test fun vlessReality() {
        val e = ShareLink.parse("vless://11111111-2222-3333-4444-555555555555@203.0.113.12:443?security=reality&sni=example.com&fp=chrome&pbk=PUBKEY&sid=ab12&flow=xtls-rprx-vision&type=tcp#Amsterdam%201")!!
        assertEquals("Amsterdam 1", e.name)
        val o = e.outbound
        assertEquals("vless", o.getString("type")); assertEquals(443, o.getInt("server_port"))
        assertEquals("xtls-rprx-vision", o.getString("flow"))
        val t = o.getJSONObject("tls")
        assertEquals("example.com", t.getString("server_name"))
        assertEquals("PUBKEY", t.getJSONObject("reality").getString("public_key"))
        assertEquals("chrome", t.getJSONObject("utls").getString("fingerprint"))
    }

    @Test fun vlessWebSocket() {
        val o = ShareLink.parse("vless://u@198.51.100.40:8443?security=tls&type=ws&path=%2Fws&host=cdn.example.com#F")!!.outbound
        val tr = o.getJSONObject("transport")
        assertEquals("ws", tr.getString("type")); assertEquals("/ws", tr.getString("path"))
        assertEquals("cdn.example.com", tr.getJSONObject("headers").getString("Host"))
    }

    @Test fun trojanDefaultsToTls() {
        val o = ShareLink.parse("trojan://p%40ss@203.0.113.65:443#NY")!!.outbound
        assertEquals("p@ss", o.getString("password")); assertTrue(o.getJSONObject("tls").getBoolean("enabled"))
    }

    @Test fun shadowsocksBothForms() {
        val c = Base64.getEncoder().encodeToString("aes-256-gcm:secret".toByteArray())
        val a = ShareLink.parse("ss://$c@192.0.2.77:8388#Helsinki")!!
        assertEquals("aes-256-gcm", a.outbound.getString("method")); assertEquals("Helsinki", a.name)
        val old = Base64.getEncoder().encodeToString("chacha20-ietf-poly1305:pw@192.0.2.77:8389".toByteArray())
        assertEquals(8389, ShareLink.parse("ss://$old")!!.outbound.getInt("server_port"))
    }

    @Test fun hysteria2() {
        val o = ShareLink.parse("hy2://pw@192.0.2.77:443?sni=example.com&insecure=1#H")!!.outbound
        assertEquals("hysteria2", o.getString("type")); assertTrue(o.getJSONObject("tls").getBoolean("insecure"))
    }

    @Test fun junkIsSkipped() {
        assertNull(ShareLink.parse("https://example.com"))
        assertNull(ShareLink.parse("vless://broken"))
    }

    @Test fun base64Subscription() {
        val body = Base64.getEncoder().encodeToString("vless://u@203.0.113.12:443#A\ntrojan://p@203.0.113.65:443#B\njunk".toByteArray())
        assertEquals(listOf("A", "B"), ShareLink.parseSubscription(body).map { it.name })
    }
}

class EngineConfigTest {
    private val a = ShareLink.parse("vless://u@203.0.113.12:443#A")!!
    private val b = ShareLink.parse("trojan://p@203.0.113.65:443#B")!!

    @Test fun routesSitesBeforeAppsAndMainLast() {
        val plan = Plan(listOf(a, b), main = Target.Auto,
            apps = mapOf("org.telegram.messenger" to Target.Via(a.id), "com.spotify.music" to Target.Direct),
            sites = listOf(SiteGroup("Stripe", listOf("stripe.com", "*.stripe.network"), Target.Via(b.id))))
        val c = JSONObject(EngineConfig.build(plan))
        val rules = c.getJSONObject("route").getJSONArray("rules")
        val site = (0 until rules.length()).map { rules.getJSONObject(it) }.indexOfFirst { it.has("domain_suffix") }
        val app = (0 until rules.length()).map { rules.getJSONObject(it) }.indexOfFirst { it.has("package_name") }
        assertTrue(site in 0 until app)
        assertEquals("stripe.network", rules.getJSONObject(site).getJSONArray("domain_suffix").getString(1))
        assertEquals("exit:${b.id}", rules.getJSONObject(site).getString("outbound"))
        assertEquals("auto", c.getJSONObject("route").getString("final"))
        val auto = (0 until c.getJSONArray("outbounds").length()).map { c.getJSONArray("outbounds").getJSONObject(it) }.first { it.getString("tag") == "auto" }
        assertEquals("urltest", auto.getString("type")); assertEquals(2, auto.getJSONArray("outbounds").length())
    }

    @Test fun killSwitchIsStrictRoute() {
        val on = JSONObject(EngineConfig.build(Plan(listOf(a), killSwitch = true))).getJSONArray("inbounds").getJSONObject(0)
        val off = JSONObject(EngineConfig.build(Plan(listOf(a), killSwitch = false))).getJSONArray("inbounds").getJSONObject(0)
        assertTrue(on.getBoolean("strict_route")); assertTrue(!off.getBoolean("strict_route"))
        assertEquals("app.lanes.android", on.getJSONArray("exclude_package").getString(0))
    }

    @Test fun missingExitFallsBackToAuto() {
        val c = JSONObject(EngineConfig.build(Plan(listOf(a), main = Target.Via("gone:1"))))
        assertEquals("auto", c.getJSONObject("route").getString("final"))
    }

    @Test fun noExitsGoesDirectWithoutDnsDetour() {
        val c = JSONObject(EngineConfig.build(Plan()))
        assertEquals("direct", c.getJSONObject("route").getString("final"))
        val tags = (0 until c.getJSONArray("outbounds").length()).map { c.getJSONArray("outbounds").getJSONObject(it).getString("tag") }
        assertTrue("auto" !in tags)
        val remote = c.getJSONObject("dns").getJSONArray("servers").getJSONObject(0)
        assertTrue(!remote.has("detour"))
    }

    @Test fun dnsFollowsMainExit() {
        val c = JSONObject(EngineConfig.build(Plan(listOf(a), main = Target.Via(a.id))))
        assertEquals("exit:${a.id}", c.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).getString("detour"))
    }
}
