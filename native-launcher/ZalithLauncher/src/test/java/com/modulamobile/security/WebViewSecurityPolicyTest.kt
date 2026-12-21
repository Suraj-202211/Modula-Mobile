package com.modulamobile.security

import com.movtery.zalithlauncher.ui.components.isAllowedPlayerSkinUrl
import com.movtery.zalithlauncher.ui.components.quoteJsString
import com.movtery.zalithlauncher.ui.screens.content.isAllowedWebViewUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSecurityPolicyTest {

    @Test
    fun webViewScreenAllowsOnlyValidHttpsUrls() {
        assertTrue(isAllowedWebViewUrl("https://github.com/Suraj-202211/Modula-Mobile"))
        assertTrue(isAllowedWebViewUrl("https://example.com:8443/docs?a=1"))

        val blockedUrls = listOf(
            null,
            "",
            "   ",
            "http://example.com",
            "file:///etc/passwd",
            "content://com.example.provider/secret",
            "javascript:alert(1)",
            "intent://example.com#Intent;scheme=https;end",
            "https://",
            "not a url",
            "https://example.com:99999/"
        )
        for (url in blockedUrls) {
            assertFalse("Expected URL to be blocked: '$url'", isAllowedWebViewUrl(url))
        }
    }

    @Test
    fun playerSkinAllowsOnlyAppAssetsOrigin() {
        assertTrue(isAllowedPlayerSkinUrl("https://appassets.androidplatform.net/assets/skinview/skinview.html"))
        assertTrue(isAllowedPlayerSkinUrl("https://appassets.androidplatform.net/skins/abc.png"))
        assertTrue(isAllowedPlayerSkinUrl("https://appassets.androidplatform.net/capes/xyz.png"))

        assertFalse(isAllowedPlayerSkinUrl("http://appassets.androidplatform.net/assets/skinview/skinview.html"))
        assertFalse(isAllowedPlayerSkinUrl("https://evil.example.com/skin.png"))
        assertFalse(isAllowedPlayerSkinUrl("file:///data/data/pkg/files/skin.png"))
        assertFalse(isAllowedPlayerSkinUrl("javascript:alert(1)"))
    }

    @Test
    fun quoteJsStringEscapesSpecialCharacters() {
        val malicious = "abc');alert(1);//\\\"\n"
        val quoted = quoteJsString(malicious)
        assertTrue("Quoted value must start and end with double quotes: $quoted", quoted.startsWith("\"") && quoted.endsWith("\""))
        assertFalse("Quoted value must not contain raw newline: $quoted", quoted.contains("\n"))
        assertTrue("Quoted value must escape inner double quote: $quoted", quoted.contains("\\\""))
    }
}

