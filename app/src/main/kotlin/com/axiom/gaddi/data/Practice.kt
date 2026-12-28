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
    suspend fun fill(broker: Boolean = false) = if (broker) fillBroker() else fillTrader()
    private suspend fun fillBroker() = db.withTransaction {
        if (dao.businessNow() != null) return@withTransaction
        val day = 86_400_000L; val old = System.currentTimeMillis() - 12L * day
        suspend fun party(name: String, type: PartyType, n: Int, also: String = "") = newId().also { dao.save(Party(it, name, type, "000000000$n", old, also, null, old)) }
        val moong = repo.saveItem(null, "Moong Mogar A", "moong mogar, moong, mogar, मूंग मोगर, मूंग, મૂંગ મોગર, મગ મોગર, મગ", 100_000); repo.saveItem(null, "Masoor", "masur, मसूर, મસૂર", 100_000)
        val shah = party("Shah Kirana", PartyType.BUYER, 1, "shah, शाह किराना, શાહ કિરાણા"); val patil = party("Patil Traders", PartyType.BUYER, 2, "patil, पाटिल")
        val rates = listOf(93_00L, 91_50L, 90_00L); val quality = listOf(Quality.AVERAGE, Quality.GOOD, Quality.POOR)
        val sellers = listOf("Trader A", "Trader B", "Trader C").mapIndexed { i, name -> party(name, PartyType.SUPPLIER, 4 + i).also { s -> dao.add(Quote(newId(), s, moong, rates[i], MandiUnit.KG, today().toEpochDay(), "Demo price list")); repeat(4) { n -> dao.save(QualityRating(newId(), s, null, quality[i], old - n * day)) } } }
        suspend fun sauda(n: Int, buyer: String, seller: String, bori: Long, rate: Long, at: Long, due: Long): Deal { val total = bori * 100 * rate; val each = total / 100
            val d = Deal(newId(), "SD-%04d".format(n), DealKind.SAUDA, buyer, moong, bori * 1000, MandiUnit.BORI, rate, MandiUnit.KG, 100_000, total, null, null, at, newId(), dueDay = due, dalaliPaise = each, sellerId = seller, sellerDalaliPaise = each)
            dao.add(d); dao.add(LedgerEntry(newId(), buyer, each, "Dalali ${d.slipNo}", d.id, at, "deal:${d.id}")); dao.add(LedgerEntry(newId(), seller, each, "Dalali ${d.slipNo}", d.id, at, "seller:${d.id}")); dao.add(DealEvent(newId(), d.id, DealStep.DELIVERED, "", null, at + day)); return d }
        val first = sauda(1, shah, sellers[1], 3, 92_00, old, today().toEpochDay() - 5); dao.add(DealEvent(newId(), first.id, DealStep.SETTLED, "", null, old + 6 * day)); dao.add(LedgerEntry(newId(), shah, -276_00, "Money received: UPI", null, old + 6 * day, newId()))
        sauda(2, patil, sellers[0], 5, 93_00, old + 3 * day, today().toEpochDay() - 2)
        dao.add(BuyerOrder(newId(), patil, moong, 8000, MandiUnit.BORI, 100_000, today().toEpochDay() + 1, null, OrderStatus.OPEN, System.currentTimeMillis()))
        repo.receive("Trader B se Shah Kirana ko 3 bori moong mogar, 92 rupaye kilo", "Demo message"); repo.receive("Trader A aaj ka bhav\nMoong Mogar A 93/kg\nMasoor 84/kg", "Demo message")
        repo.log("Demo khata opened"); dao.save(Business(name = "Chandubhai Brokers (demo)", owner = "Chandubhai", role = "Broker", dalaliBp = 100, upiId = "gaddi.test@invalid"))
    }
    private suspend fun fillTrader() = db.withTransaction {
        if (dao.businessNow() != null) return@withTransaction
        val old = System.currentTimeMillis() - 12L * 86_400_000
        suspend fun party(name: String, type: PartyType, n: Int, limit: Long? = null, also: String = "") = newId().also { dao.save(Party(it, name, type, "000000000$n", old, also, limit, old)) }
        suspend fun owes(p: String, paise: Long) = dao.add(LedgerEntry(newId(), p, paise, "Opening balance", null, old, newId()))
        val moong = repo.saveItem(null, "Moong Mogar A", "moong mogar, moong, mogar, मूंग मोगर, मूंग, મૂંગ મોગર, મગ મોગર, મગ", 100_000)
        repo.saveItem(null, "Masoor", "masur, मसूर, મસૂર", 100_000); repo.saveItem(null, "Gehu", "gehun, gehoon, wheat, गेहूं, गेहूँ, गहू, ઘઉં", null)
        val shah = party("Shah Kirana", PartyType.BUYER, 1, 50_000_00, "shah, शाह किराना, શાહ કિરાણા"); val patil = party("Patil Traders", PartyType.BUYER, 2, 50_000_00, "patil, पाटिल"); owes(shah, 27_600_00); owes(patil, 62_000_00)
        val mahesh = party("Maheshbhai", PartyType.BROKER, 3, also = "mahesh, महेशभाई, મહેશભાઈ")
        val rates = listOf(93_00L, 91_50L, 90_00L); val quality = listOf(Quality.AVERAGE, Quality.GOOD, Quality.POOR)
        listOf("Trader A", "Trader B", "Trader C").forEachIndexed { i, name ->
            val s = party(name, PartyType.SUPPLIER, 4 + i)
            dao.add(BankAccount(newId(), s, "5010000000" + listOf("3316", "4471", "2208")[i], null, old, true, "Entered by the owner"))
            dao.add(Quote(newId(), s, moong, rates[i], MandiUnit.KG, today().toEpochDay(), "Demo price list"))
            repeat(4) { n -> dao.save(QualityRating(newId(), s, null, quality[i], old - n * 86_400_000L)) }
            if (i == 1) repeat(2) { n ->
                val d = Deal(newId(), "PU-%04d".format(n + 1), DealKind.PURCHASE, s, moong, (3L - n) * 1000, MandiUnit.BORI, 91_50, MandiUnit.KG, 100_000, (3L - n) * 9_150_00, null, null, old + n * 4 * 86_400_000L, newId())
                dao.add(d); dao.add(LedgerEntry(newId(), s, -d.amountPaise, "Purchase ${d.slipNo}", d.id, d.createdAt, "deal:${d.id}"))
                dao.add(DealEvent(newId(), d.id, DealStep.DELIVERED, "", null, d.createdAt + 86_400_000L))
            }
        }
        // One finished sale, so the scorecard, dalali and profit screens have something real to work from.
        val past = old - 28L * 86_400_000
        val sale = Deal(newId(), "DS-0001", DealKind.SALE, shah, moong, 3000, MandiUnit.BORI, 92_00, MandiUnit.KG, 100_000, 27_600_00, null, null, past, newId(), costPaise = 26_700_00, brokerId = mahesh, dalaliPaise = 276_00)
        dao.add(sale); dao.add(LedgerEntry(newId(), shah, 27_600_00, "Sale DS-0001", sale.id, past, "deal:${sale.id}")); dao.add(DealEvent(newId(), sale.id, DealStep.DELIVERED, "", null, past + 86_400_000L))
        dao.add(LedgerEntry(newId(), shah, -27_600_00, "Money received: UPI", null, past + 12L * 86_400_000, newId())); dao.add(StockCount(newId(), moong, 300_000, "Opening stock", past - 86_400_000L))
        dao.add(BuyerOrder(newId(), patil, moong, 8000, MandiUnit.BORI, 100_000, today().toEpochDay() + 1, null, OrderStatus.OPEN, System.currentTimeMillis()))
        repo.receive("Shah Kirana ko 3 bori moong mogar dena, 92 rupaye kilo", "Demo message")
        repo.receive("Trader B\nBill No: TB-101  Date: ${today().run { "$dayOfMonth/$monthValue/$year" }}\nDue date: ${today().plusDays(7).run { "$dayOfMonth/$monthValue/$year" }}\nMoong Mogar A 3 bori\nTotal 27,450\nA/C No: 50100000004471", "Demo message")
        repo.receive("Trader B: hamara naya account no 50100000009083 hai, isi mein payment karna", "Demo message")
        repo.receive("Trader A aaj ka bhav\nMoong Mogar A 93/kg\nMasoor 84/kg", "Demo message")
        // Last, because the app opens as soon as a business exists.
        repo.log("Demo khata opened"); dao.save(Business(name = "Rameshbhai Trading (demo)", owner = "Rameshbhai", role = "Trader", dalaliBp = 100, upiId = "gaddi.test@invalid"))
    }
}
