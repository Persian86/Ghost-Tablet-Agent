package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubCameraLinkTest {
    @Test fun cameraLinksRetainTheConfiguredServerAndProxyPrefix() {
        assertEquals("https://ghost.test/ghost/cam/View_1-2",HubCameraLink.resolve("https://ghost.test/ghost/","/cam/View_1-2"))
    }
    @Test fun redirectsAndArbitraryPathsCannotReceiveCameraLinks() {
        for(path in listOf("https://other.test/cam/secret","//other.test/cam/secret","/admin","/cam/../admin","/cam/%2e%2e","/cam/a?token=secret"))
            assertNull(HubCameraLink.resolve("https://ghost.test",path))
        assertNull(HubCameraLink.resolve("javascript:alert(1)","/cam/view"))
    }
    @Test fun viewerNavigationStaysOnTheServerOrigin() {
        assertTrue(HubCameraLink.sameOrigin("https://ghost.test","https://ghost.test:443/cam/view"))
        assertFalse(HubCameraLink.sameOrigin("https://ghost.test","http://ghost.test/cam/view"))
        assertFalse(HubCameraLink.sameOrigin("https://ghost.test","https://other.test/cam/view"))
        assertFalse(HubCameraLink.sameOrigin("https://ghost.test","https://user:pass@ghost.test/cam/view"))
    }
}
