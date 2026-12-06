package app.lanes.android.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fictional servers only (RFC 5737 addresses). */
class SavedTest {
    private val l1 = "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443?security=tls&sni=example.com#One"
    private val l2 = "trojan://secret@198.51.100.20:443#Two"

    @Test fun roundTrip() {
        val s = Saved(
            subs = listOf(Subscription("a", "https://sub.example.invalid/x", "Panel", l1, 42, null)),
            manual = l2, main = Target.Via("192.0.2.10:443"),
            apps = mapOf("org.example.chat" to Target.Direct, "org.example.video" to Target.Block),
            sites = listOf(SiteGroup("Video", listOf("example.org"), Target.Auto)),
            killSwitch = false, autoUpdate = false, onboarded = true, hwid = "abc",
        )
        assertEquals(s, Saved.fromJson(s.toJson()))
    }

    @Test fun exitsFromSubsAndManualWithoutDuplicates() {
        val s = Saved(subs = listOf(Subscription("a", "u", body = "$l1\n$l2")), manual = "$l2\n$l1")
        assertEquals(listOf("192.0.2.10:443", "198.51.100.20:443"), s.exits.map { it.id })
        assertEquals(2, s.plan().exits.size)
    }

    @Test fun brokenFileGivesDefaults() {
        assertEquals(Saved(), Saved.fromJson("{not json"))
        assertEquals(Saved(), Saved.fromJson(null))
        val partial = Saved.fromJson("""{"killSwitch":false,"subs":[{"nope":1}],"main":"weird"}""")
        assertTrue(!partial.killSwitch); assertTrue(partial.subs.isEmpty()); assertEquals(Target.Auto, partial.main)
    }

    @Test fun targetsEncode() {
        for (t in listOf(Target.Auto, Target.Direct, Target.Block, Target.Via("h:1"))) assertEquals(t, Saved.decode(Saved.encode(t)))
    }
}
