package com.axiom.gaddi.rules

/** The number WhatsApp needs: country code first, digits only. Null when a saved number cannot be a mobile, such as a landline or a demo number. */
object ChatNumber {
    fun of(raw: String?): String? {
        val abroad = raw?.trim()?.let { it.startsWith("+") || it.startsWith("00") } == true
        val d = raw.orEmpty().mapNotNull { it.digitToIntOrNull() }.joinToString("").trimStart('0')
        return when {
            d.length == 10 && d[0] in '6'..'9' && !abroad -> "91$d"
            d.startsWith("91") -> d.takeIf { it.length == 12 && it[2] in '6'..'9' }
            abroad && d.length in 8..15 -> d
            else -> null
        }
    }
    /** Easy to check at a glance: 98765 43210. */
    fun show(number: String) = if (number.length == 12 && number.startsWith("91")) "${number.substring(2, 7)} ${number.substring(7)}" else "+$number"
}
