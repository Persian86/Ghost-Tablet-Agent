package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test

class PrivacyLinksTest {
    @Test fun stripsCredentialsPathsQueriesAndFragments(){
        assertEquals("https://ghost.local:8780/",PrivacyLinks.dashboard("https://name:secret@ghost.local:8780/files/private?k=device-key#private"))
    }
    @Test fun rejectsNonWebOrInvalidDestinations(){
        for(value in listOf("javascript:alert(1)","file:///private","https:///missing","not a url",""))assertNull(PrivacyLinks.dashboard(value))
    }
    @Test fun permitsLocalServersAndIpv6(){
        assertEquals("http://192.168.1.5:8780/",PrivacyLinks.dashboard("http://192.168.1.5:8780"))
        assertEquals("https://[::1]:8780/",PrivacyLinks.dashboard("https://[::1]:8780"))
    }
    @Test fun describesConfiguredTransportWithoutClaimingLiveConnection(){
        assertEquals("Not paired",PrivacyLinks.transport("https://ghost.local",true,false))
        assertEquals("HTTP configured · not encrypted",PrivacyLinks.transport("http://ghost.local",true,true))
        assertEquals("HTTPS configured · system certificate trust",PrivacyLinks.transport("https://ghost.local",false,true))
        assertEquals("HTTPS configured · certificate pinned",PrivacyLinks.transport("https://ghost.local",true,true))
        assertEquals("Server address invalid",PrivacyLinks.transport("invalid",false,true))
    }
}
