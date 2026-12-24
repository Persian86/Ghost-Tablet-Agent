package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class CompanionAttentionTest {
    @Test fun attentionEasesInAndReturnsToCentre() {
        val attention=GhostAttention();attention.focus(1f,-1f,0)
        assertEquals(0f,attention.sample(0,"idle").yaw,0.001f)
        val first=attention.sample(16,"idle")
        assertTrue(first.yaw>0 && first.yaw<1)
        for(t in 32L..2000L step 16)attention.sample(t,"idle")
        assertEquals(5f,attention.sample(2016,"idle").yaw,.1f)
        for(t in 2032L..11000L step 16)attention.sample(t,"idle")
        assertEquals(0f,attention.sample(11016,"idle").yaw,.01f)
    }
    @Test fun invalidAndExtremeTargetsRemainFiniteAndBounded() {
        val attention=GhostAttention();attention.focus(Float.NaN,Float.POSITIVE_INFINITY,0)
        repeat(100){val pose=attention.sample(it*16L,"idle");assertTrue(pose.yaw.isFinite());assertTrue(pose.pitch.isFinite())}
        attention.focus(900f,-900f,1600)
        repeat(100){val pose=attention.sample(1600+it*16L,"idle");assertTrue(pose.yaw in -5f..5f);assertTrue(pose.pitch in -2.5f..2.5f)}
    }
    @Test fun listeningNodsAreSmallAndReturnWithoutOscillation() {
        val attention=GhostAttention();attention.acknowledge(0);var maximum=0f
        for(t in 0L..6000L step 16){maximum=maxOf(maximum,attention.sample(t,"listening").pitch)}
        assertTrue(maximum in .5f..2.4f)
        assertEquals(0f,attention.sample(6016,"idle").pitch,.01f)
    }
    @Test fun sleepSuppressesNewAttentionTargets() {
        val attention=GhostAttention();attention.focus(1f,1f,0);attention.acknowledge(0)
        repeat(100){assertEquals(GhostAttention.Pose(),attention.sample(it*16L,"sleeping"))}
    }
    @Test fun returningAfterABackgroundPauseDoesNotJump() {
        val attention=GhostAttention();attention.focus(1f,0f,0);attention.sample(0,"idle")
        val before=attention.sample(16,"idle").yaw
        val after=attention.sample(600000,"idle").yaw
        assertTrue(after>=0 && after<=before)
    }
    @Test fun finalTranscriptsChooseOnlyUnambiguousCards() {
        assertEquals(ResponseTopic.Topic.WEATHER,ResponseTopic.from("Will it rain in Richmond?"))
        assertEquals(ResponseTopic.Topic.TIMERS,ResponseTopic.from("Set a pasta timer for ten minutes"))
        assertEquals(ResponseTopic.Topic.CALENDAR,ResponseTopic.from("What's on my calendar?"))
        assertNull(ResponseTopic.from("Tell me a joke"))
        assertNull(ResponseTopic.from("What's the weather and my calendar?"))
        assertNull(ResponseTopic.from("Don't show the weather"))
        assertNull(ResponseTopic.from("Do not open my calendar"))
        assertNull(ResponseTopic.from("I like brainteasers"))
    }
}
