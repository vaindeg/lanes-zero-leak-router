package app.lanes.android.engine

import org.json.JSONArray
import org.json.JSONObject

/** A subscription: its link (never logged or shown in full), the panel's title, the last body and when it came. */
data class Subscription(
    val id: String,
    val url: String,
    val name: String = "",
    val body: String = "",
    val updated: Long = 0,
    val error: String? = null,
)

/**
 * Everything the user set up, as saved on disk (filesDir/lanes.json). Pure data, so the JVM tests cover the format.
 * Exits come from the subscriptions plus links pasted by hand; the first one with an id wins.
 */
data class Saved(
    val subs: List<Subscription> = emptyList(),
    val manual: String = "",
    val main: Target = Target.Auto,
    val apps: Map<String, Target> = emptyMap(),
    val sites: List<SiteGroup> = emptyList(),
    val killSwitch: Boolean = true,
    val autoUpdate: Boolean = true,
    val onboarded: Boolean = false,
    val hwid: String = "",
) {
    val exits: List<Exit> by lazy {
        val seen = HashSet<String>()
        (subs.flatMap { ShareLink.parseSubscription(it.body) } + ShareLink.parseSubscription(manual)).filter { seen.add(it.id) }
    }

    /** The main route as it really works: with no servers yet everything goes direct. */
    val effectiveMain: Target get() = if (exits.isEmpty()) Target.Direct else main

    fun plan() = Plan(exits = exits, main = main, apps = apps, sites = sites, killSwitch = killSwitch)

    fun toJson(): String = JSONObject()
        .put("v", 1)
        .put("subs", JSONArray(subs.map {
            JSONObject().put("id", it.id).put("url", it.url).put("name", it.name).put("body", it.body)
                .put("updated", it.updated).apply { it.error?.let { e -> put("error", e) } }
        }))
        .put("manual", manual)
        .put("main", encode(main))
        .put("apps", JSONObject().apply { apps.toSortedMap().forEach { (k, v) -> put(k, encode(v)) } })
        .put("sites", JSONArray(sites.map {
            JSONObject().put("name", it.name).put("domains", JSONArray(it.domains)).put("target", encode(it.target))
        }))
        .put("killSwitch", killSwitch)
        .put("autoUpdate", autoUpdate)
        .put("onboarded", onboarded)
        .put("hwid", hwid)
        .toString()

    companion object {
        fun encode(t: Target): String = when (t) {
            is Target.Via -> "exit:${t.exitId}"
            Target.Auto -> "auto"
            Target.Direct -> "direct"
            Target.Block -> "block"
        }

        fun decode(s: String?): Target = when {
            s == null -> Target.Auto
            s.startsWith("exit:") -> Target.Via(s.removePrefix("exit:"))
            s == "direct" -> Target.Direct
            s == "block" -> Target.Block
            else -> Target.Auto
        }

        /** Reads a saved file; anything unreadable gives the defaults rather than a crash. */
        fun fromJson(text: String?): Saved {
            if (text.isNullOrBlank()) return Saved()
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return Saved()
            fun <T> arr(name: String, f: (JSONObject) -> T): List<T> {
                val a = o.optJSONArray(name) ?: return emptyList()
                return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> runCatching { f(j) }.getOrNull() } }
            }
            return Saved(
                subs = arr("subs") {
                    Subscription(it.getString("id"), it.getString("url"), it.optString("name"), it.optString("body"),
                        it.optLong("updated"), if (it.has("error")) it.getString("error") else null)
                },
                manual = o.optString("manual"),
                main = decode(o.optString("main", "auto")),
                apps = o.optJSONObject("apps")?.let { a -> a.keys().asSequence().associateWith { decode(a.optString(it)) } } ?: emptyMap(),
                sites = arr("sites") {
                    val d = it.getJSONArray("domains")
                    SiteGroup(it.getString("name"), (0 until d.length()).map(d::getString), decode(it.optString("target")))
                },
                killSwitch = o.optBoolean("killSwitch", true),
                autoUpdate = o.optBoolean("autoUpdate", true),
                onboarded = o.optBoolean("onboarded", false),
                hwid = o.optString("hwid"),
            )
        }
    }
}
