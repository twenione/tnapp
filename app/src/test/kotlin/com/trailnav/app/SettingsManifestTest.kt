package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class SettingsManifestTest {
    @Test
    fun settingsActivityIsRegisteredAsNotExported() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(
            Regex("""<activity\s+android:name="\.SettingsActivity"\s+android:exported="false"\s*/>""")
                .containsMatchIn(manifest),
        )
    }
}
