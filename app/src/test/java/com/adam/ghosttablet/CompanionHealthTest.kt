package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class CompanionHealthTest {
    @Test fun reconnectCountdownUsesMonotonicTimeAndNeverGoesNegative() {
        val health=ConnectionHealth("retrying",6500)
        assertTrue(health.message(1000).contains("6s"))
        assertTrue(health.message(6499).contains("1s"))
        assertTrue(health.message(7000).contains("reconnecting"))
        assertFalse(health.message(7000).contains("-"))
    }
    @Test fun approvalAndRevocationAreDifferentFromAnOfflineRetry() {
        assertTrue(ConnectionHealth("approval").message(0).contains("approval"))
        assertTrue(ConnectionHealth("signin").message(0).contains("pairing"))
        assertFalse(ConnectionHealth("online").message(0).contains("unavailable"))
    }
    @Test fun retryButtonIsThrottledWithoutBlockingAutomaticRecovery() {
        val gate=ConnectionRetry();assertTrue(gate.allow(0));assertFalse(gate.allow(100))
        assertFalse(gate.allow(4999));assertTrue(gate.allow(5000));assertFalse(gate.allow(5001))
    }
    @Test fun lateResultsCannotChangeTheCurrentRequest() {
        val state=ActionFeedback();state.begin("old","Home action",0);state.begin("new","Device action",10)
        assertFalse(state.finish("old","confirmed","old","",20))
        assertEquals("working",state.snapshot(20)?.phase)
        assertTrue(state.finish("new","accepted","Device action","Device acknowledged",30))
        assertEquals("accepted",state.snapshot(30)?.phase)
    }
    @Test fun cancelledActionsStayUncertainWhenALateSuccessArrives() {
        val state=ActionFeedback();state.begin("one","Home action",0)
        assertTrue(state.cancel(listOf("one"),10));assertFalse(state.finish("one","confirmed","Home action","",20))
        assertEquals("unconfirmed",state.snapshot(20)?.phase)
        assertTrue(state.snapshot(20)!!.detail.contains("may have run"))
    }
    @Test fun cancellingAnotherSessionDoesNotRemoveACompletedReceipt() {
        val state=ActionFeedback();state.begin("one","Home action",0);state.finish("one","confirmed","Home action","State matches",10)
        assertFalse(state.cancel(listOf("old:one","one"),20));assertEquals("confirmed",state.snapshot(20)?.phase)
    }
    @Test fun acknowledgementsAndVerifiedStatesHaveDifferentLabels() {
        val state=ActionFeedback();state.begin("one","Home action",0);state.finish("one","accepted","Home action","Accepted",1)
        assertEquals("Request acknowledged",state.snapshot(2)?.title)
        state.begin("two","Home action",3);state.finish("two","confirmed","Home action","State matches",4)
        assertEquals("State confirmed",state.snapshot(5)?.title)
    }
    @Test fun oldServerOrUnknownStatusesNeverBecomeSuccess() {
        val state=ActionFeedback();state.begin("one","Home action",0);state.finish("one","done","Home action","",10)
        assertEquals("unconfirmed",state.snapshot(20)?.phase)
    }
    @Test fun receiptsExpireAndDismissWithoutReappearingOnLateReplies() {
        val state=ActionFeedback();state.begin("one","Home action",0);state.finish("one","failed","Home action","No request sent",10)
        assertNotNull(state.snapshot(45009));assertNull(state.snapshot(45010))
        state.begin("two","Home action",0);state.dismiss();assertFalse(state.finish("two","confirmed","Home action","",1));assertNull(state.snapshot(1))
    }
    @Test fun pendingRequestsDoNotExpireIntoFakeSuccess() {
        val state=ActionFeedback();state.begin("one","Home action",0)
        assertEquals("working",state.snapshot(210000)?.phase)
        assertTrue(state.cancel(listOf("one"),210001));assertEquals("unconfirmed",state.snapshot(210001)?.phase)
    }
    @Test fun feedbackIsBoundedAndContainsNoRawActionArguments() {
        val state=ActionFeedback();state.begin("one","Home action",0);state.finish("one","confirmed","x".repeat(100),"y".repeat(1000)+"\n",1)
        assertEquals(80,state.snapshot(2)!!.label.length);assertEquals(240,state.snapshot(2)!!.detail.length)
    }
    @Test fun savedHomeOnlySpeaksUpWhenRefreshingKeepsFailing() {
        val home=SavedHome();assertNull(home.message(0))
        home.set(true,1_000);assertNull(home.message(60_000))
        home.set(true,100_000)                                  // a second miss doesn't start the count again
        assertTrue(home.message(181_000)!!.contains("3 minutes"))
        home.set(false,190_000);assertNull(home.message(900_000))
        home.set(true,900_000);assertNull(home.message(901_000))
    }
}
