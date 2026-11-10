package com.adam.ghosttablet
import org.junit.Assert.*
import org.junit.Test
class AnimationBudgetTest {
 @Test fun conversationPreservesPlaybackCadence(){assertEquals(33L,AnimationBudget.delay(true,saving=true));assertEquals(33L,AnimationBudget.delay(true,sleeping=true))}
 @Test fun restingAndBatterySaverReduceWork(){assertEquals(50L,AnimationBudget.delay(false));assertEquals(100L,AnimationBudget.delay(false,sleeping=true));assertEquals(100L,AnimationBudget.delay(false,saving=true))}
 @Test fun flightAndTricksKeepMotionCadence(){assertEquals(33L,AnimationBudget.delay(false,moving=true));assertEquals(66L,AnimationBudget.delay(false,moving=true,saving=true))}
}
