package com.axiom.gaddi.rules

import java.math.BigDecimal
import kotlin.math.absoluteValue
import java.math.RoundingMode

/** Indian grouping: 1234567 -> "12,34,567" */
private fun grouped(digits: String): String { val head = digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed(); return if (head.isEmpty()) digits else head + "," + digits.takeLast(3) }

/** All money is whole paise in a Long. Nothing in Gaddi uses Double for money. */
object Money {
    /** 16380000 -> "₹1,63,800"; 9150 -> "₹91.50" */
    fun format(paise: Long): String {
        val abs = BigDecimal(paise).abs()
        val rupees = abs.divideToIntegralValue(BigDecimal(100)).toPlainString()
        val rest = abs.remainder(BigDecimal(100)).toInt()
        return (if (paise < 0) "−₹" else "₹") + grouped(rupees) + if (rest == 0) "" else ".%02d".format(rest)
    }

    /** "2,760", "₹91.50", "१२०" -> paise. Null when it is not a clean non-negative amount. */
    fun parse(text: String): Long? {
        val clean = text.asciiDigits().replace(Regex("[₹,\\s]|(?i)rs\\.?|/-"), "")
        if (!Regex("\\d{1,12}(\\.\\d{1,2})?").matches(clean)) return null
        return BigDecimal(clean).movePointRight(2).longValueExact()
    }
}

/** Quantities are stored in thousandths, so 2.5 quintal = 2500. */
object Quantity {
    fun parse(text: String): Long? {
        val clean = text.asciiDigits().replace(",", "").trim()
        if (!Regex("\\d{1,9}(\\.\\d{1,3})?").matches(clean)) return null
        return BigDecimal(clean).movePointRight(3).longValueExact().takeIf { it > 0 }
    }
    fun format(milli: Long): String = BigDecimal(milli.absoluteValue).movePointLeft(3).stripTrailingZeros().toPlainString().split(".").let { p -> (if (milli < 0) "-" else "") + grouped(p[0]) + p.drop(1).joinToString("") { ".$it" } }
}

enum class MandiUnit(val label: String) {
    KG("kg"), QUINTAL("quintal"), BORI("bori"), KATTA("katta");
    val isBag get() = this == BORI || this == KATTA
}

data class LineTotal(val amountPaise: Long?, val weightGrams: Long?, val explanation: String)

object Trade {
    private fun gramsPer(unit: MandiUnit, bagGrams: Long?): BigDecimal? = when (unit) {
        MandiUnit.KG -> BigDecimal(1_000)
        MandiUnit.QUINTAL -> BigDecimal(100_000)
        else -> bagGrams?.takeIf { it > 0 }?.let(::BigDecimal)
    }

    /**
     * Total for one line. Bag weight is never assumed: if the sum needs it and it is unknown, the
     * amount is null and the explanation says what is missing.
     */
    fun lineTotal(qtyMilli: Long, unit: MandiUnit, ratePaise: Long, rateUnit: MandiUnit, bagGrams: Long?): LineTotal =
        try { work(qtyMilli, unit, ratePaise, rateUnit, bagGrams) } catch (_: ArithmeticException) { LineTotal(null, null, "That is too large. Check the quantity and the rate.") }
    private fun work(qtyMilli: Long, unit: MandiUnit, ratePaise: Long, rateUnit: MandiUnit, bagGrams: Long?): LineTotal {
        val qty = BigDecimal(qtyMilli).movePointLeft(3)
        val perUnit = gramsPer(unit, bagGrams)
        val grams = perUnit?.multiply(qty)
        val q = Quantity.format(qtyMilli)
        if (unit == rateUnit) {
            val amount = qty.multiply(BigDecimal(ratePaise)).toPaise()
            return LineTotal(amount, grams?.toPaise(), "$q ${unit.label} × ${Money.format(ratePaise)}/${unit.label}")
        }
        val perRate = gramsPer(rateUnit, bagGrams)
        if (grams == null || perRate == null) {
            return LineTotal(null, null, "Set the bag weight to work out the total")
        }
        val rateQty = grams.divide(perRate, 9, RoundingMode.HALF_UP)
        val bag = if (bagGrams != null && (unit.isBag || rateUnit.isBag)) " × ${Quantity.format(bagGrams)} kg" else ""
        val middle = "$q ${unit.label}$bag = ${rateQty.stripTrailingZeros().toPlainString()} ${rateUnit.label}"
        return LineTotal(rateQty.multiply(BigDecimal(ratePaise)).toPaise(), grams.toPaise(),
            "$middle × ${Money.format(ratePaise)}/${rateUnit.label}")
    }

    /** Converts any quoted rate to paise per quintal so lists in different units can be compared. */
    fun perQuintal(ratePaise: Long, rateUnit: MandiUnit, bagGrams: Long?): Long? {
        val grams = gramsPer(rateUnit, bagGrams) ?: return null
        return BigDecimal(ratePaise).multiply(BigDecimal(100_000)).divide(grams, 0, RoundingMode.HALF_UP).takeIf { it <= MOST }?.toLong()
    }

    /** ₹1 lakh crore. Far above any deal, and low enough that later sums such as tax and margin cannot overflow. */
    private val MOST = BigDecimal(100_000_000_000_000)
    private fun BigDecimal.toPaise(): Long { val v = setScale(0, RoundingMode.HALF_UP); if (v > MOST) throw ArithmeticException("too large"); return v.toLong() }
}

/** Devanagari (०-९) and Gujarati (૦-૯) digits to 0-9. */
fun String.asciiDigits(): String = buildString(length) {
    for (c in this@asciiDigits) append(
        when (c) {
            in '०'..'९' -> '0' + (c - '०')
            in '૦'..'૯' -> '0' + (c - '૦')
            else -> c
        },
    )
}
