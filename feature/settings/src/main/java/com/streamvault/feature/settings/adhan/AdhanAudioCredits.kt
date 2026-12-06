package com.streamvault.feature.settings.adhan

/** Verified Commons file-page licences; these names, titles and licence IDs are legal metadata. */
object AdhanAudioCredits {
    data class Entry(val attribution: String, val source: String, val license: String, val licenseUrl: String)
    private const val COMMONS = "https://commons.wikimedia.org/wiki/File:"
    val entries = listOf(
        Entry("Beautiful adhan · Adam-synagda · CC0 1.0",
            COMMONS + "Beautiful_adhan.ogg", "CC0 1.0",
            "https://creativecommons.org/publicdomain/zero/1.0/"),
        Entry("Azan · Andrewler · CC BY-SA 4.0",
            COMMONS + "Azan.ogg", "CC BY-SA 4.0",
            "https://creativecommons.org/licenses/by-sa/4.0/"),
        Entry("The Adhan - Muslim Call to Prayer - Aaqib Azeez · Aaqib Azeez / Atcovi · CC BY-SA 4.0",
            COMMONS + "The_Adhan_-_Muslim_Call_to_Prayer_-_Aaqib_Azeez.mp3", "CC BY-SA 4.0",
            "https://creativecommons.org/licenses/by-sa/4.0/"),
        Entry("Muslim calling to prayer · Aishatu98 · CC0 1.0",
            COMMONS + "Muslim_calling_to_prayer.ogg", "CC0 1.0",
            "https://creativecommons.org/publicdomain/zero/1.0/"),
        Entry("33937 ejaz215 call-to-prayer-from-the-prophet-s-mo · ejaz215 · CC BY 3.0",
            COMMONS + "33937_ejaz215_call-to-prayer-from-the-prophet-s-mo.ogg", "CC BY 3.0",
            "https://creativecommons.org/licenses/by/3.0/")
    )
}
