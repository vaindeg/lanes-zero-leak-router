package app.lanes.android.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdaterTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    // RFC 8032 §7.1, tests 1 and 2.
    private val pk1 = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
    private val sig1 = hex("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b")
    private val pk2 = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
    private val sig2 = hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")

    @Test fun rfcVectorsVerify() {
        assertTrue(Ed25519.verify(pk1, sig1, ByteArray(0)))
        assertTrue(Ed25519.verify(pk2, sig2, byteArrayOf(0x72)))
    }

    @Test fun tamperedFails() {
        assertFalse(Ed25519.verify(pk2, sig2, byteArrayOf(0x73)))
        assertFalse(Ed25519.verify(pk1, sig2, byteArrayOf(0x72)))
        val bad = sig2.clone().also { it[10] = (it[10] + 1).toByte() }
        assertFalse(Ed25519.verify(pk2, bad, byteArrayOf(0x72)))
        assertFalse(Ed25519.verify(pk2, ByteArray(10), byteArrayOf(0x72)))
    }

    @Test fun fileCheckStreams() {
        val f = File.createTempFile("lanes", ".apk").apply { writeBytes(byteArrayOf(0x72)); deleteOnExit() }
        val b64 = java.util.Base64.getEncoder()
        assertTrue(Updater.verifyFile(f, b64.encodeToString(sig2) + "\n", b64.encodeToString(pk2)))
        assertFalse(Updater.verifyFile(f, "not base64!", b64.encodeToString(pk2)))
        assertFalse(Updater.verifyFile(f, b64.encodeToString(sig2), Updater.PUBLIC_KEY))
    }

    @Test fun versions() {
        assertTrue(Updater.newer("0.10.0", "0.9.9"))
        assertTrue(Updater.newer("v1.0", "0.99"))
        assertFalse(Updater.newer("0.9", "0.9.0"))
        assertFalse(Updater.newer("0.8.4", "0.9"))
        assertTrue(Updater.newer("0.9.1-beta", "0.9"))
    }

    @Test fun releaseNeedsApkAndSig() {
        val full = """{"tag_name":"v0.9.0","body":"notes","assets":[
            {"name":"Lanes-0.9.0.zip","browser_download_url":"https://example.invalid/z"},
            {"name":"Lanes-0.9.0.apk","browser_download_url":"https://example.invalid/a"},
            {"name":"Lanes-0.9.0.apk.sig","browser_download_url":"https://example.invalid/s"}]}"""
        val r = Updater.parseRelease(full)!!
        assertEquals("0.9.0", r.version); assertEquals("https://example.invalid/a", r.apkUrl); assertEquals("https://example.invalid/s", r.sigUrl)
        assertNull(Updater.parseRelease("""{"tag_name":"v0.8.4","assets":[{"name":"Lanes-0.8.4.zip","browser_download_url":"x"}]}"""))
    }
}

/** Checks a real signed release with the real key when LANES_RELEASE_ZIP points at Lanes-<ver>.zip (its .sig beside it). */
class RealReleaseTest {
    @Test fun realReleaseVerifies() {
        val path = System.getenv("LANES_RELEASE_ZIP") ?: return
        val zip = File(path); val sig = File("$path.sig")
        assertTrue(Updater.verifyFile(zip, sig.readText()))
    }
}
