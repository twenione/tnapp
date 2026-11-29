package com.trailnav.app

import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class UiTokensTest {
    @Test
    fun colorTokensMatchTheSpecificationAndAreUniqueOpaqueValues() {
        val expected = linkedMapOf(
            "tn_bg" to "#FFF6F7F4",
            "tn_text" to "#FF13201A",
            "tn_text_sub" to "#FF3D4A43",
            "tn_text_sub2" to "#FF4A564F",
            "tn_surface" to "#FFFFFFFF",
            "tn_border" to "#FFD5DBD3",
            "tn_divider" to "#FFEEF1EC",
            "tn_primary" to "#FF1F6B45",
            "tn_primary_dark" to "#FF164F33",
            "tn_primary_tint" to "#FFE3F1E8",
            "tn_on_route" to "#FF2E8B57",
            "tn_warn" to "#FFC2410C",
            "tn_warn_text" to "#FF9A3412",
            "tn_warn_tint" to "#FFFFF4E5",
            "tn_danger_text" to "#FFB42318",
            "tn_card_dark" to "#FF13201A",
            "tn_card_dark_sub" to "#FFCFE3D6",
            "tn_card_dark_divider" to "#FF33463B",
            "tn_card_dark_icon" to "#FF24352C",
            "tn_button_gray" to "#FFE9ECE8",
            "tn_switch_off" to "#FFC5CCC6",
            "tn_scrim" to "#FF59615C",
            "tn_ribbon_box" to "#FFDCE6DE",
            "tn_ribbon_band" to "#FFB9D3C1",
        )
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val path = Path.of("src/main/res/values/colors.xml")
        val document = Files.newInputStream(path).use { factory.newDocumentBuilder().parse(it) }
        val colors = document.getElementsByTagName("color")
        val names = (0 until colors.length).map { index ->
            colors.item(index).attributes.getNamedItem("name").nodeValue
        }
        assertEquals(expected.size, colors.length)
        assertEquals(names.size, names.toSet().size)
        val actual = (0 until colors.length).associate { index ->
            val color = colors.item(index)
            color.attributes.getNamedItem("name").nodeValue to color.textContent.trim()
        }
        expected.forEach { (name, value) ->
            assertEquals(value, actual[name], name)
            assertEquals("#FF", value.take(3), "$name must be an opaque 8-digit color")
            assertEquals(9, value.length, "$name must use #AARRGGBB")
        }
    }
}
