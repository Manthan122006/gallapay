package com.axiom.gaddi.rules

import org.junit.Assert.*
import org.junit.Test

class ChatNumberTest {
    @Test fun everyUsualWayOfWritingAnIndianMobile() { for (s in listOf("9876543210", "98765 43210", "+91 98765-43210", "919876543210", "09876543210", "0091 9876543210", "+919876543210", "९८७६५४३२१०")) assertEquals(s, "919876543210", ChatNumber.of(s)) }
    /** A wrong guess would open a stranger's chat, so anything doubtful is refused. */
    @Test fun neverGuesses() { for (s in listOf(null, "", "0000000001", "000000000012", "2227838318", "02227838318", "98765", "98765432101", "911234567890", "+91 22 2783 8318", "abc")) assertNull("$s", ChatNumber.of(s)) }
    @Test fun numbersFromAbroadNeedTheirCode() { assertEquals("971501234567", ChatNumber.of("+971 50 123 4567")); assertEquals("971501234567", ChatNumber.of("00971501234567")); assertNull(ChatNumber.of("971501234567")) }
    @Test fun shownInTwoParts() { assertEquals("98765 43210", ChatNumber.show("919876543210")); assertEquals("+971501234567", ChatNumber.show("971501234567")) }
}
