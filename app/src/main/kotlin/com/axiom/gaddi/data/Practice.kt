package com.axiom.gaddi.data

import androidx.room.withTransaction
import com.axiom.gaddi.rules.MandiUnit
import com.axiom.gaddi.rules.Quality
import javax.inject.Inject

/**
 * Illustrative test data for the practice database only. Supplier rates and quality are placeholders
 * until the team approves the demo values. Phone numbers start with 00000 so they cannot ring anyone.
 */
class Practice @Inject constructor(private val db: GaddiDb, private val dao: GaddiDao, private val repo: Repo) {
    suspend fun fill() = db.withTransaction {
        if (dao.businessNow() != null) return@withTransaction
        val old = System.currentTimeMillis() - 12L * 86_400_000
        suspend fun party(name: String, type: PartyType, n: Int, limit: Long? = null, also: String = "") = newId().also { dao.save(Party(it, name, type, "000000000$n", old, also, limit, old)) }
        suspend fun owes(p: String, paise: Long) = dao.add(LedgerEntry(newId(), p, paise, "Opening balance", null, old, newId()))
        val moong = repo.saveItem(null, "Moong Mogar A", "moong mogar, moong, mogar, मूंग मोगर, મૂંગ મોગર", 100_000)
        repo.saveItem(null, "Masoor", "masur, मसूर, મસૂર", 100_000); repo.saveItem(null, "Gehu", "gehun, gehoon, wheat, गेहूं, गेहूँ, गहू, ઘઉં", null)
        owes(party("Shah Kirana", PartyType.BUYER, 1, 50_000_00, "shah, शाह किराना, શાહ કિરાણા"), 27_600_00); owes(party("Patil Traders", PartyType.BUYER, 2, 50_000_00, "patil, पाटिल"), 62_000_00)
        party("Maheshbhai", PartyType.BROKER, 3, also = "mahesh, महेशभाई, મહેશભાઈ")
        val rates = listOf(93_00L, 91_50L, 90_00L); val quality = listOf(Quality.AVERAGE, Quality.GOOD, Quality.POOR)
        listOf("Trader A", "Trader B", "Trader C").forEachIndexed { i, name ->
            val s = party(name, PartyType.SUPPLIER, 4 + i)
            dao.add(BankAccount(newId(), s, "5010000000" + listOf("3316", "4471", "2208")[i], null, old, true, "Entered by the owner"))
            dao.add(Quote(newId(), s, moong, rates[i], MandiUnit.KG, today().toEpochDay(), "Practice price list"))
            repeat(4) { n -> dao.save(QualityRating(newId(), s, null, quality[i], old - n * 86_400_000L)) }
            if (i == 1) repeat(2) { n ->
                val d = Deal(newId(), "PU-%04d".format(n + 1), DealKind.PURCHASE, s, moong, (3L - n) * 1000, MandiUnit.BORI, 91_50, MandiUnit.KG, 100_000, (3L - n) * 9_150_00, null, null, old + n * 4 * 86_400_000L, newId())
                dao.add(d); dao.add(LedgerEntry(newId(), s, -d.amountPaise, "Purchase ${d.slipNo}", d.id, d.createdAt, "deal:${d.id}"))
            }
        }
        repo.receive("Shah Kirana ko 3 bori moong mogar dena, 92 rupaye kilo", "Practice message")
        repo.receive("Trader B\nBill No: TB-101  Date: ${today().run { "$dayOfMonth/$monthValue/$year" }}\nMoong Mogar A 3 bori\nTotal 27,450\nA/C No: 50100000004471", "Practice message")
        repo.receive("Trader B: hamara naya account no 50100000009083 hai, isi mein payment karna", "Practice message")
        repo.receive("Trader A aaj ka bhav\nMoong Mogar A 93/kg\nMasoor 84/kg", "Practice message")
        // Last, because the app opens as soon as a business exists.
        repo.setUp("Rameshbhai Trading (practice)", "Rameshbhai", "Trader")
    }
}
