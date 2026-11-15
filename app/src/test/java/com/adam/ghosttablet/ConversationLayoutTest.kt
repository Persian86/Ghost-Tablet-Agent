package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class ConversationLayoutTest {
    @Test fun absentCardsLeaveTheWholeStageToGhost() {
        assertEquals(ConversationLayout.Plan(false,0,0,0,false),ConversationLayout.plan(1000,500,false))
    }
    @Test fun wideLandscapeUsesASupportingCardWithRoomForTheCharacter() {
        val p=ConversationLayout.plan(1100,480,true)
        assertTrue(p.side);assertFalse(p.compact)
        assertTrue(p.cardWidth in 240..360);assertTrue(1100-p.cardWidth-p.gap>=280)
        assertEquals(480,p.cardHeight)
    }
    @Test fun shortWindowsOfferCompactDetailsAndRetainAvatarSpace() {
        val p=ConversationLayout.plan(600,300,true)
        assertFalse(p.side);assertTrue(p.compact)
        assertTrue(300-p.cardHeight-p.gap>=190)
        assertTrue(p.cardHeight>=64)
    }
    @Test fun portraitAndLargeFontsDoNotOverflowTheStage() {
        for(w in listOf(0,200,360,600,720,1100))for(h in listOf(0,100,180,300,600,900))for(font in listOf(1f,1.5f,2f,Float.NaN)) {
            val p=ConversationLayout.plan(w,h,true,font)
            assertTrue(p.cardWidth in 0..w);assertTrue(p.cardHeight in 0..h)
            assertTrue(p.gap>=0)
            if(p.side)assertTrue(p.cardWidth+p.gap<=w) else assertTrue(p.cardHeight+p.gap<=h)
        }
    }
    @Test fun captionsUseLessRoomOnShortOrLargeFontDisplays() {
        assertEquals(1,ConversationLayout.captionLines(400,1f))
        assertEquals(1,ConversationLayout.captionLines(900,1.5f))
        assertEquals(2,ConversationLayout.captionLines(900,1f))
    }
}
