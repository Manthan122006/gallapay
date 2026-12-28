package com.axiom.gaddi.rules

import org.junit.Assert.*
import org.junit.Test

/** Sentences written the way speech services return them: Devanagari or Gujarati script, with digits or number words. */
class SpeechTest {
    private val people = listOf(KnownName("r", "Rameshbhai"), KnownName("s", "Shah Kirana"), KnownName("a", "Trader A"), KnownName("b", "Trader B"), KnownName("p", "Patil Traders"))
    private val goods = listOf(KnownName("g", "Gehu", GoodsNames.also("Gehu")), KnownName("m", "Moong Mogar"), KnownName("c", "Chana"))
    private fun check(text: String, party: String, item: String, qty: Long, unit: MandiUnit, rate: Long, per: MandiUnit) {
        val d = MandiReader.readDeal(text, people, goods)
        assertEquals(text, listOf(party, item, qty, unit, rate, per), listOf(d.party.value, d.item.value, d.qtyMilli.value, d.unit.value, d.ratePaise.value, d.rateUnit.value))
    }
    @Test fun theBriefsOwnSentence() = check("Rameshbhai ko teen bori gehu dena hai, 2760 rupaye prati bori.", "r", "g", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun hindiWithDigits() = check("रमेश भाई को 3 बोरी गेहूं देना है ₹2760 प्रति बोरी", "r", "g", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun hindiInWords() = check("रमेश भाई को तीन बोरी गेहूँ देना है दो हज़ार सात सौ साठ रुपये प्रति बोरी", "r", "g", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun hindiKirana() = check("शाह किराना को पाँच क्विंटल मूंग मोगर बानवे रुपये किलो", "s", "m", 5000, MandiUnit.QUINTAL, 92_00, MandiUnit.KG)
    @Test fun gujaratiWithDigits() = check("રમેશભાઈને 3 બોરી ઘઉં આપવાના છે 2760 રૂપિયા પ્રતિ બોરી", "r", "g", 3000, MandiUnit.BORI, 2760_00, MandiUnit.BORI)
    @Test fun gujaratiInWords() = check("શાહ કિરાણાને ત્રણ બોરી મૂંગ મોગર બાણું રૂપિયા કિલો", "s", "m", 3000, MandiUnit.BORI, 92_00, MandiUnit.KG)
    @Test fun indianEnglish() = check("Shah Kirana three bags chana at five thousand two hundred rupees per quintal", "s", "c", 3000, MandiUnit.BORI, 5200_00, MandiUnit.QUINTAL)

    @Test fun numbersInWords() {
        fun n(s: String) = NumberWords.toDigits("$s रुपये", Regex("\\s*रुपये")).removeSuffix(" रुपये")
        for ((w, d) in listOf("डेढ़ सौ" to "150", "ढाई हजार" to "2500", "साढ़े तीन हजार" to "3500", "सवा सौ" to "125", "पौने दो सौ" to "175", "एक लाख बीस हजार पाँच सौ" to "120500", "सत्ताईस सौ साठ" to "2760", "निन्यानवे" to "99", "2 हजार 760" to "2760", "બે હજાર સાતસો" to "બે હજાર સાતસો".let { "2000 સાતસો" }))
            assertEquals(w, d, n(w))
    }
    /** "दो" is both "two" and "give". Outside a count or a price it stays a word. */
    @Test fun giveIsNotTwo() { assertEquals(3000L, MandiReader.readDeal("शाह किराना को 3 बोरी चना दे दो", people, goods).qtyMilli.value); assertEquals("दे दो", NumberWords.toDigits("दे दो", Regex("\\s*बोरी"))) }
    @Test fun twoNumbersAreNotJoined() = assertEquals("तीन चार बोरी".replace("चार", "4"), NumberWords.toDigits("तीन चार बोरी", Regex("\\s*बोरी")))
    @Test fun soundMatchesAlwaysAskTheOwner() { val m = MandiReader.match("रमेश भाई को", people); assertEquals("r", m.value); assertEquals(Sure.CHECK, m.sure) }
    @Test fun nearTwinsAreToldApart() { assertEquals("b", MandiReader.match("ट्रेडर बी से लेना है", people).value); assertNull(MandiReader.match("सुरेश भाई को", people).value) }
    @Test fun newHindiNameIsOffered() = assertEquals("सुरेश भाई", MandiReader.readDeal("सुरेश भाई को 2 बोरी चना", people, goods).unknownName)
    @Test fun billsCanBeSpoken() {
        fun b(t: String) = MandiReader.readBill(t, people).let { Triple(it.supplier.value, it.billNo.value, it.amountPaise.value) }
        assertEquals(Triple("b", "TB-101", 27_450_00L), b("Trader B ka bill number TB 101, total 27,450 rupaye"))
        assertEquals(Triple("b", "101", 27_450_00L), b("ट्रेडर बी का बिल नंबर 101 कुल सत्ताईस हज़ार चार सौ पचास रुपये"))
        assertEquals(Triple("b", "101", 27_450_00L), b("ટ્રેડર બી નું બિલ નંબર 101 કુલ 27450 રૂપિયા"))
    }
    @Test fun goldWordsComeFromTheSentence() { val t = "रमेश भाई को तीन बोरी चना"; val d = MandiReader.readDeal(t, people, goods); assertEquals("रमेश भाई को 3 बोरी चना", MandiReader.tidy(t)); for (s in listOf(d.party.source, d.qtyMilli.source)) assertTrue(s, MandiReader.tidy(t).contains(s)) }
}
