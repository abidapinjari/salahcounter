package com.namazcounter.domain

data class Prayer(
    val id: String,
    val name: String,
    val rakats: Int,
    val detail: String = "",
)

object Prayers {
    val all: List<Prayer> = listOf(
        Prayer("fajr_fard", "Fajr", 2, "Fard"),
        Prayer("dhuhr_fard", "Dhuhr", 4, "Fard"),
        Prayer("asr_fard", "Asr", 4, "Fard"),
        Prayer("maghrib_fard", "Maghrib", 3, "Fard"),
        Prayer("isha_fard", "Isha", 4, "Fard"),
        Prayer("jumuah", "Jumu'ah", 2, "Fard"),
        Prayer("witr", "Witr", 3, "Wajib / Sunnah mu'akkadah"),
        Prayer("duha", "Duha (Chasht)", 2, "Forenoon prayer"),
        Prayer("tahajjud", "Tahajjud", 2, "Night vigil prayer"),
        Prayer("sunnah_2", "Sunnah / Nafl (2)", 2, "Two rakats"),
        Prayer("sunnah_4", "Sunnah (4)", 4, "Four rakats"),
        Prayer("taraweeh", "Taraweeh", 2, "Ramadan night prayer"),
    )

    fun custom(rakats: Int) = Prayer("custom_$rakats", "Custom", rakats.coerceIn(1, 12))
}
