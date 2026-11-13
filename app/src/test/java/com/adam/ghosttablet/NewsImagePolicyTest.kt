package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class NewsImagePolicyTest {
    @Test fun publisherImagesNeverUsePlainHttpCredentialsOrLocalAddresses() {
        assertTrue(NewsImagePolicy.allowed("https://images.publisher.example/photo.jpg"))
        for(url in listOf("http://images.publisher.example/x", "https://user:password@publisher.example/x",
            "https://127.0.0.1/x", "https://192.168.1.1/x", "https://[::1]/x", "https://camera.local/x",
            "https://localhost/x", "https://publisher.example:8443/x", "file:///photo.jpg", "javascript:alert(1)", "")) {
            assertFalse(url,NewsImagePolicy.allowed(url))
        }
    }
    @Test fun decodeSamplingBoundsMemoryForPortraitAndLandscapePhotos() {
        assertEquals(1,NewsImagePolicy.sample(400,300))
        for((w,h) in listOf(4000 to 3000,3000 to 4000,16000 to 1000)) {
            val n=NewsImagePolicy.sample(w,h)
            assertTrue(w/n<=1024);assertTrue(h/n<=1024)
            assertEquals(0,n and (n-1))
        }
    }
}
