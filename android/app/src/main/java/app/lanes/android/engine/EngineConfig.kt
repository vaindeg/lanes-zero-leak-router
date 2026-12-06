package app.lanes.android.engine

import org.json.JSONArray
import org.json.JSONObject

/** Where traffic goes: through one exit, through the auto group (fastest working exit), direct, or nowhere. */
sealed class Target {
    data class Via(val exitId: String) : Target()
    data object Auto : Target()
    data object Direct : Target()
    data object Block : Target()
}

data class SiteGroup(val name: String, val domains: List<String>, val target: Target)

/** What the user set up: exits, the main route, per-app routes (by package), site groups. */
data class Plan(
    val exits: List<Exit> = emptyList(),
    val main: Target = Target.Auto,
    val apps: Map<String, Target> = emptyMap(),
    val sites: List<SiteGroup> = emptyList(),
    val killSwitch: Boolean = true,
)

/**
 * Builds the sing-box config for the Android tunnel. Mirrors the macOS rules: site rules before app rules, apps by
 * package name, everything else to the main route. The kill switch keeps the tunnel's strict routes up, so nothing goes
 * out around it; Lanes itself is excluded from the tunnel so its server checks never loop.
 */
object EngineConfig {
    const val AUTO = "auto"
    const val DIRECT = "direct"
    const val BLOCK = "block"

    /** With no exits yet, "auto" and unknown exits fall back to direct, so the tunnel still starts. */
    fun tag(t: Target, plan: Plan): String = when (t) {
        is Target.Via -> if (plan.exits.any { it.id == t.exitId }) "exit:${t.exitId}" else tag(Target.Auto, plan)
        Target.Auto -> if (plan.exits.isEmpty()) DIRECT else AUTO
        Target.Direct -> DIRECT
        Target.Block -> BLOCK
    }

    fun build(plan: Plan, selfPackage: String = "app.lanes.android"): String {
        val outbounds = JSONArray()
        for (e in plan.exits) outbounds.put(JSONObject(e.outbound.toString()).put("tag", "exit:${e.id}"))
        val exitTags = plan.exits.map { "exit:${it.id}" }
        if (exitTags.isNotEmpty()) outbounds.put(
            JSONObject().put("type", "urltest").put("tag", AUTO).put("outbounds", JSONArray(exitTags))
                .put("url", "https://www.gstatic.com/generate_204").put("interval", "3m").put("tolerance", 50)
        )
        outbounds.put(JSONObject().put("type", "direct").put("tag", DIRECT))
        outbounds.put(JSONObject().put("type", "block").put("tag", BLOCK))

        val rules = JSONArray()
        rules.put(JSONObject().put("action", "sniff"))
        rules.put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        rules.put(JSONObject().put("ip_is_private", true).put("outbound", DIRECT))
        for (g in plan.sites) {
            val domains = g.domains.map { it.trim().lowercase().removePrefix("*.").removePrefix(".") }.filter { it.isNotEmpty() }
            if (domains.isEmpty()) continue
            rules.put(JSONObject().put("domain_suffix", JSONArray(domains)).put("outbound", tag(g.target, plan)))
        }
        plan.apps.entries.groupBy { tag(it.value, plan) }.toSortedMap().forEach { (out, list) ->
            rules.put(JSONObject().put("package_name", JSONArray(list.map { it.key }.sorted())).put("outbound", out))
        }

        val tun = JSONObject().put("type", "tun").put("tag", "tun")
            .put("address", JSONArray(listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126")))
            .put("mtu", 9000).put("auto_route", true).put("strict_route", plan.killSwitch).put("stack", "mixed")
            .put("exclude_package", JSONArray(listOf(selfPackage)))

        // DNS goes the main way; sing-box refuses a detour to a plain direct (or block) outbound, so those use none.
        val remote = JSONObject().put("type", "https").put("tag", "remote").put("server", "1.1.1.1")
        tag(plan.main, plan).let { if (it != DIRECT && it != BLOCK) remote.put("detour", it) }
        val dns = JSONObject()
            .put("servers", JSONArray()
                .put(remote)
                .put(JSONObject().put("type", "local").put("tag", "local")))
            .put("final", "remote").put("strategy", "prefer_ipv4")

        return JSONObject()
            .put("log", JSONObject().put("level", "warn"))
            .put("dns", dns)
            .put("inbounds", JSONArray().put(tun))
            .put("outbounds", outbounds)
            .put("route", JSONObject().put("rules", rules).put("final", tag(plan.main, plan)).put("auto_detect_interface", true)
                .put("default_domain_resolver", "local"))
            .toString(2)
    }
}
