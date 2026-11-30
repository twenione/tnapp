package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse

class NoNetworkPermissionTest {
    @Test
    fun manifestDoesNotRequestInternetPermission() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse(
            manifest.contains("android.permission.INTERNET"),
            "첫 실행 사실 안내 글 (first_run_privacy_note) 이 거짓이 된다 — 문구를 다시 결정할 것",
        )
    }
}
