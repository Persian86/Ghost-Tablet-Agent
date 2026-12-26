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
    @org.junit.Test fun theLoadingPictureKeepsItsShapeAndIsNeverTiny() {
        org.junit.Assert.assertEquals(1280 to 230,GhostFrameCheck.within(1280,230,360,1280))      // it used to be 256 by 46
        org.junit.Assert.assertEquals(360 to 360,GhostFrameCheck.within(900,900,360,1280))
        org.junit.Assert.assertEquals(160 to 28,GhostFrameCheck.within(1280,230,32,160))
        org.junit.Assert.assertEquals(1 to 1,GhostFrameCheck.within(0,0,32,160))
    }
}
