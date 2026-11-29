package com.jaafer12.tarjoman

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccurateGateTest {
    private var t = 1_000L
    private val gate = AccurateGate { t }

    @Test fun oneFailureKeepsIt() { gate.failed(); assertTrue(gate.usable()) }

    @Test fun twoFailuresPauseItForFiveMinutes() {
        gate.failed(); gate.failed()
        assertFalse(gate.usable())
        t += AccurateGate.PAUSE_MS - 1; assertFalse(gate.usable())
        t += 1; assertTrue(gate.usable())
    }

    @Test fun anAnswerInBetweenStartsTheCountAgain() {
        gate.failed(); gate.worked(); gate.failed()
        assertTrue(gate.usable())
    }

    @Test fun afterThePauseTwoMoreFailuresPauseItAgain() {
        gate.failed(); gate.failed(); t += AccurateGate.PAUSE_MS
        gate.failed(); assertTrue(gate.usable())
        gate.failed(); assertFalse(gate.usable())
    }
}
