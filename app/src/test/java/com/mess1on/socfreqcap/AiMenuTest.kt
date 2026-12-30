// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import org.junit.Assert.*
import org.junit.Test

class AiMenuTest {
    @Test fun localPreviewDoesNotChangeConsentOrUnsetCaps(){
        val current=mapOf("BIG_OFFLINE" to 0,"GPU_BOOST_OFF" to 1,"GPU_PCT" to 35,"CPU_PCT_BIG" to 70,"CPU_PCT_LITTLE" to 100)
        assertEquals(mapOf("CPU_PCT_BIG" to 73,"GPU_PCT" to 38),localDomainChanges(TuneDomain.LIMIT,current,1))
        assertEquals(mapOf("CPU_PCT_BIG" to 67,"CPU_PCT_LITTLE" to 97),localDomainChanges(TuneDomain.LIMIT,current,-1))
        assertTrue(localDomainChanges(TuneDomain.APP,mapOf("video_gpu" to 0,"audio_gpu" to 90),1).isEmpty())
        assertTrue(localDomainChanges(TuneDomain.SMART,mapOf("FSM_GPU_GAME" to 50,"FSM_LEARN" to 1),-1).isEmpty())
    }
    @Test fun undoIsBoundToOneGenerationAndScope(){
        val current=mapOf("CPU_PCT_BIG" to 72)
        val u=DomainUndo(TuneDomain.LIMIT,"stamp",current,mapOf("CPU_PCT_BIG" to 75),50L)
        assertTrue(u.valid("stamp" to current,300049L))
        assertFalse(u.valid("stamp" to current,300050L))
        assertFalse(u.valid("stamp" to current,49L))
        assertFalse(u.valid("other" to current,51L))
        assertFalse(u.valid("stamp" to mapOf("CPU_PCT_BIG" to 80),51L))
        assertFalse(u.copy(domain=TuneDomain.SMART).valid("stamp" to current,51L))
        assertFalse(u.copy(restore=mapOf("CPU_PCT_BIG" to 101)).valid("stamp" to current,51L))
    }
    @Test fun pendingDomainIsNotAnEmptySession(){
        val s=StudioState(null,false,"cap")
        assertFalse(s.hasRequest); s.domainRequest="fixture";assertTrue(s.hasRequest)
        s.domainPending=true;s.domainRequest=null;assertTrue(s.hasRequest)
        s.domainPending=false;assertFalse(s.hasRequest)
    }
    @Test fun customProviderCannotSilentlyRetryOrFallback(){
        assertFalse(canRetryGuest("CUSTOM_ERROR"));assertFalse(canRetryGuest("TLS_ERROR"))
        assertTrue(canRetryGuest("NETWORK_ERROR"));assertFalse(canRetryGuest("AI_INVALID_RESPONSE"))
    }
}
