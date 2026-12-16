package com.axiom.gaddi.rules

import org.junit.Assert.*
import org.junit.Test

class GreetingTest {
    @Test fun neutralUnlessChosen() { assertEquals(Greet.DAY, Greet.entries.first()); assertEquals("Good morning, Ahmedbhai", Greet.line(Greet.DAY, "", "Ahmedbhai", 9, Show.EN)); assertEquals("शुभ संध्या, Rameshbhai", Greet.line(Greet.DAY, "", "Rameshbhai", 20, Show.HI)) }
    @Test fun usesOnlyTheChosenPhrase() { assertEquals("Assalamu Alaikum, Ahmedbhai", Greet.line(Greet.SALAAM, "", "Ahmedbhai", 9, Show.EN)); assertEquals("કેમ છો, Maheshbhai?", Greet.line(Greet.KEM_CHO, "", "Maheshbhai", 9, Show.GU)); assertEquals("Vanakkam, Selvi", Greet.line(Greet.OWN, " Vanakkam ", "Selvi", 9, Show.EN)) }
    @Test fun canBeSwitchedOff() = assertNull(Greet.line(Greet.NONE, "", "Rameshbhai", 9, Show.EN))
    @Test fun notEveryVisit() { val h = 3_600_000L; assertTrue(Greet.due(0, 10 * h)); assertFalse(Greet.due(10 * h, 11 * h)); assertTrue(Greet.due(10 * h, 14 * h)) }
}
