package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class HubCameraLinkTest {
    @Test fun cameraLinksRetainTheConfiguredServerAndProxyPrefix() {
        assertEquals("https://ghost.test/ghost/cam/View_1-2",HubCameraLink.resolve("https://ghost.test/ghost/","/cam/View_1-2"))
        assertEquals("https://ghost.test/cam/abc?bare=1",HubCameraLink.resolve("https://ghost.test","/cam/abc",bare=true))
        assertNull(HubCameraLink.resolve("https://ghost.test","/cam/abc?bare=1",bare=true))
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
    @Test fun viewerOpensCameraAndFamilyMapLinksOnly() {
        assertTrue(HubCameraLink.viewerPath("/cam/abc") && HubCameraLink.viewerPath("/track/Ab_9-x") && HubCameraLink.viewerPath("/family/Ab_9-x"))
        for(path in listOf("/track/../admin","/track/a?b=c","/tracks/a","/track/","/admin"))
            assertFalse(path,HubCameraLink.viewerPath(path))
        assertNull(HubCameraLink.resolve("https://ghost.test","/track/abc"))   // the embedded camera grid stays cameras-only
        assertTrue(HubCameraLink.isMap("/track/abc") && HubCameraLink.isMap("/family/abc"));assertFalse(HubCameraLink.isMap("/cam/abc"))
    }
    @Test fun onlyGoogleMapsLinksLeaveTheViewer() {
        assertTrue(HubCameraLink.isGoogleMaps("https://www.google.com/maps/dir/?api=1&destination=-37.7,144.8"))
        for(url in listOf("http://www.google.com/maps/x","https://www.google.com/search?q=x","https://evil.test/maps/x",
                "https://www.google.com.evil.test/maps","https://user@www.google.com/maps"))
            assertFalse(url,HubCameraLink.isGoogleMaps(url))
    }

    @Test fun onlyAServerIssuedBrushPageOpens() {
        assertTrue(HubCameraLink.brushPath("/brush/AbCdEf0123456789_-xyzABC"))
        for(path in listOf("/brush/close","/brush/","/brush/AbCdEf0123456789/state","/cam/AbCdEf0123456789xyz","https://example.com/brush/AbCdEf0123456789xyz","/brush/../admin/AbCdEf0123456789"))
            assertFalse(path,HubCameraLink.brushPath(path))
        assertFalse(HubCameraLink.viewerPath("/brush/AbCdEf0123456789_-xyzABC"))
    }
}
