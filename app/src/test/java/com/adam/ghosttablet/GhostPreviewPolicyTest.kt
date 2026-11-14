package com.adam.ghosttablet

import org.junit.Assert.assertEquals
import org.junit.Test

class GhostPreviewPolicyTest {
    private val p=GhostPreviewPolicy
    @Test fun settingsReturnRetainsVerifiedCharacterUntilNewFrame() {
        assertEquals(GhostPreviewPolicy.Mode.HIDDEN,p.mode(true,true,false,true))
        // Settings destroys the texture; the new view has a retained 3D frame.
        assertEquals(GhostPreviewPolicy.Mode.SNAPSHOT,p.mode(true,false,false,true))
        assertEquals(GhostPreviewPolicy.Mode.HIDDEN,p.mode(true,true,false,true))
    }
    @Test fun coldOrChangedStyleLoadDoesNotFlashFlatCharacter() {
        assertEquals(GhostPreviewPolicy.Mode.LOADING,p.mode(true,false,false,false))
        assertEquals(GhostPreviewPolicy.Mode.SNAPSHOT,p.mode(true,false,true,true))
    }
    @Test fun compactShortcutAndRealGraphicsFailureStayVisible() {
        assertEquals(GhostPreviewPolicy.Mode.COMPACT,p.mode(false,false,false,false))
        assertEquals(GhostPreviewPolicy.Mode.FALLBACK,p.mode(true,false,true,false))
    }
}
