package live.forza.horizon

import live.forza.horizon.data.SamplePlace
import live.forza.horizon.data.clock
import live.forza.horizon.data.compassName
import live.forza.horizon.data.degrees
import live.forza.horizon.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonTest {
    @Test fun `newer versions compare by number, not text`() {
        assertTrue(Updater.isNewer("0.1.10", "0.1.9"))
        assertTrue(Updater.isNewer("v0.2.0", "0.1.99"))
        assertFalse(Updater.isNewer("0.1.9", "0.1.9"))
        assertFalse(Updater.isNewer("0.1.8", "0.1.9"))
    }

    @Test fun `release json gives version, apk and notes`() {
        val r = Updater.parse(
            """{"tag_name":"v0.1.7","body":"## What's new\r\n\r\n- One\r\n- Two\r\n\r\nTap the file\n- not a note\n## More\n- no",
            "assets":[{"name":"notes.txt","browser_download_url":"x"},{"name":"horizon.apk","size":5,"browser_download_url":"https://a/b.apk"}]}""",
        )!!
        assertEquals("0.1.7", r.version)
        assertEquals("https://a/b.apk", r.url)
        assertEquals(listOf("One", "Two"), r.notes)
        assertNull(Updater.parse("""{"tag_name":"v1","assets":[]}"""))
    }

    @Test fun `sun is up by day and down at night`() {
        assertTrue(SamplePlace.sunHeight(13.5f) > .1f)
        assertTrue(SamplePlace.sunHeight(1f) < -.3f)
        assertEquals(SamplePlace.sunHeight(2f), SamplePlace.sunHeight(26f), .001f)
    }

    @Test fun `labels`() {
        assertEquals("\u22121°", degrees(-1.2f))
        assertEquals("0°", degrees(-.4f))
        assertEquals("00:30", clock(24.5f))
        assertEquals("north", compassName(350f))
    }
}
