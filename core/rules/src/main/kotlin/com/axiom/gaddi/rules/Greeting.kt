package com.axiom.gaddi.rules

enum class Show(val label: String) { EN("English"), HI("हिन्दी"), MR("मराठी"), GU("ગુજરાતી") }

/**
 * How Gaddi greets the person, chosen by them and never worked out from a name, language or place. Each entry is only a
 * phrase; nothing here is labelled with or linked to a religion.
 */
enum class Greet(val en: String, val hi: String, val gu: String) {
    /** The default: by the time of day. */
    DAY("By time of day", "समय के अनुसार", "સમય પ્રમાણે"),
    NAMASTE("Namaste", "नमस्ते", "નમસ્તે"), NAMASKAR("Namaskar", "नमस्कार", "નમસ્કાર"), KEM_CHO("Kem cho", "केम छो", "કેમ છો"), HELLO("Hello", "हैलो", "હેલો"),
    ADAAB("Adaab", "आदाब", "આદાબ"), SALAAM("Assalamu Alaikum", "अस्सलामु अलैकुम", "અસ્સલામુ અલૈકુમ"), JAI_HIND("Jai Hind", "जय हिन्द", "જય હિન્દ"), JAI_JINENDRA("Jai Jinendra", "जय जिनेन्द्र", "જય જિનેન્દ્ર"),
    JAI_SHRI_KRISHNA("Jai Shri Krishna", "जय श्री कृष्ण", "જય શ્રી કૃષ્ણ"), RAM_RAM("Ram Ram", "राम राम", "રામ રામ"), SAT_SRI_AKAL("Sat Sri Akal", "सत श्री अकाल", "સત શ્રી અકાલ"),
    OWN("My own words", "मेरे अपने शब्द", "મારા પોતાના શબ્દો"), NONE("No greeting", "कोई अभिवादन नहीं", "કોઈ અભિવાદન નહીં");
    fun label(s: Show) = when (s) { Show.EN -> en; Show.HI, Show.MR -> hi; Show.GU -> gu }

    companion object {
        private fun day(hour: Int, s: Show) = when (hour) {
            in 4..11 -> when (s) { Show.EN -> "Good morning"; Show.HI, Show.MR -> "सुप्रभात"; Show.GU -> "સુપ્રભાત" }
            in 12..16 -> when (s) { Show.EN -> "Good afternoon"; Show.HI -> "शुभ दोपहर"; Show.MR -> "शुभ दुपार"; Show.GU -> "શુભ બપોર" }
            else -> when (s) { Show.EN -> "Good evening"; Show.HI -> "शुभ संध्या"; Show.MR -> "शुभ संध्याकाळ"; Show.GU -> "શુભ સાંજ" }
        }
        /** The line for the top of Aaj, or null when there should be none. */
        fun line(g: Greet, own: String, name: String, hour: Int, s: Show): String? {
            val words = when (g) { NONE -> return null; DAY -> day(hour, s); OWN -> own.trim().ifEmpty { day(hour, s) }; else -> g.label(s) }
            val n = name.trim(); return (if (n.isEmpty()) words else "$words, $n") + if (g == KEM_CHO) "?" else ""
        }
        /** A greeting is for arriving, not for every visit: once in a part of the day. */
        fun due(lastAt: Long, now: Long) = now < lastAt || now - lastAt > 3 * 3_600_000L
    }
}
