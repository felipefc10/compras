package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.felipe.compras.data.Updater

class UpdateTest {
    private val json = """{"tag_name":"v2.0.9","name":"Compras 2.0.9","body":"Build 9.",
        "assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt"},{"name":"Compras.apk","browser_download_url":"https://github.com/felipefc10/compras-releases/releases/download/v2.0.9/Compras.apk"}]}"""

    @Test fun `a newer release is offered with its apk`() {
        val r = Updater.parseLatest(json, current = 7)!!
        assertEquals(9, r.code)
        assertEquals("Compras 2.0.9", r.name)
        assertEquals("https://github.com/felipefc10/compras-releases/releases/download/v2.0.9/Compras.apk", r.apkUrl)
    }

    @Test fun `the same or an older release is not offered`() {
        assertNull(Updater.parseLatest(json, current = 9))
        assertNull(Updater.parseLatest(json, current = 12))
        assertNull(Updater.parseLatest("""{"tag_name":"v2.0.10","assets":[]}""", current = 1))
        assertNull(Updater.parseLatest("not json", current = 1))
        assertEquals(17, Updater.codeOf("v2.0.17"))
    }
}
