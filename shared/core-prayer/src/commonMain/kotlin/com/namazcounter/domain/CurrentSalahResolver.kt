package com.namazcounter.domain

/**
 * Daily Salah time windows resolved strictly from the device's local wall clock and timezone
 * (100% offline, zero location or network permissions).
 */
enum class SalahWindow(val primaryPrayerId: String) {
    FAJR("fajr_fard"),
    DUHA("duha"),
    DHUHR("dhuhr_fard"),
    JUMUAH("jumuah"),
    ASR("asr_fard"),
    MAGHRIB("maghrib_fard"),
    ISHA("isha_fard"),
    TAHAJJUD("tahajjud"),
}

/**
 * Recommended active Salah for the current local time, paired with one-tap rakat choices
 * (Sunnah / Fard / Witr) and a complete continuous queue preset for that prayer time.
 */
data class CurrentSalahRecommendation(
    val window: SalahWindow,
    val primaryPrayer: Prayer,
    val quickOptions: List<Prayer>,
    val recommendedQueue: List<Prayer>,
)

/**
 * Pure Kotlin stdlib resolver mapping local `(hour24, minute, dayOfWeekIso)` to the active
 * Salah window, one-tap rakat options, and full-Salah queue preset.
 *
 * Local time windows:
 * - `02:30 – 03:29`: Tahajjud
 * - `03:30 – 06:59`: Fajr
 * - `07:00 – 11:59`: Duha (Forenoon)
 * - `12:00 – 15:29`: Jumu'ah on Friday (`dayOfWeekIso == 5`), otherwise Dhuhr
 * - `15:30 – 17:59`: Asr
 * - `18:00 – 19:59`: Maghrib
 * - `20:00 – 02:29`: Isha
 */
object CurrentSalahResolver {

    fun resolve(
        hour24: Int,
        minute: Int,
        dayOfWeekIso: Int,
        witrRakats: Int = 3,
    ): CurrentSalahRecommendation {
        val h = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val totalMinutes = h * 60 + m
        val isFriday = dayOfWeekIso == 5
        val safeWitr = if (witrRakats == 1) 1 else 3

        val window = when {
            totalMinutes in (2 * 60 + 30) until (3 * 60 + 30) -> SalahWindow.TAHAJJUD
            totalMinutes in (3 * 60 + 30) until (7 * 60) -> SalahWindow.FAJR
            totalMinutes in (7 * 60) until (12 * 60) -> SalahWindow.DUHA
            totalMinutes in (12 * 60) until (15 * 60 + 30) -> if (isFriday) SalahWindow.JUMUAH else SalahWindow.DHUHR
            totalMinutes in (15 * 60 + 30) until (18 * 60) -> SalahWindow.ASR
            totalMinutes in (18 * 60) until (20 * 60) -> SalahWindow.MAGHRIB
            else -> SalahWindow.ISHA
        }

        val fajr = byId("fajr_fard")
        val dhuhr = byId("dhuhr_fard")
        val asr = byId("asr_fard")
        val maghrib = byId("maghrib_fard")
        val isha = byId("isha_fard")
        val jumuah = byId("jumuah")
        val duha = byId("duha")
        val tahajjud = byId("tahajjud")
        val sunnah2 = byId("sunnah_2")
        val sunnah4 = byId("sunnah_4")
        val witr = byId("witr").copy(rakats = safeWitr)

        return when (window) {
            SalahWindow.FAJR -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = fajr,
                quickOptions = listOf(sunnah2, fajr),
                recommendedQueue = listOf(sunnah2, fajr),
            )
            SalahWindow.DUHA -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = duha,
                quickOptions = listOf(duha, sunnah4),
                recommendedQueue = listOf(duha, sunnah2),
            )
            SalahWindow.JUMUAH -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = jumuah,
                quickOptions = listOf(sunnah4, jumuah, sunnah2),
                recommendedQueue = listOf(sunnah4, jumuah, sunnah2),
            )
            SalahWindow.DHUHR -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = dhuhr,
                quickOptions = listOf(sunnah4, dhuhr, sunnah2),
                recommendedQueue = listOf(sunnah4, dhuhr, sunnah2),
            )
            SalahWindow.ASR -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = asr,
                quickOptions = listOf(sunnah4, asr),
                recommendedQueue = listOf(sunnah4, asr),
            )
            SalahWindow.MAGHRIB -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = maghrib,
                quickOptions = listOf(maghrib, sunnah2),
                recommendedQueue = listOf(maghrib, sunnah2),
            )
            SalahWindow.ISHA -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = isha,
                quickOptions = listOf(isha, sunnah2, witr),
                recommendedQueue = listOf(isha, sunnah2, witr),
            )
            SalahWindow.TAHAJJUD -> CurrentSalahRecommendation(
                window = window,
                primaryPrayer = tahajjud,
                quickOptions = listOf(tahajjud, witr),
                recommendedQueue = listOf(tahajjud, witr),
            )
        }
    }

    private fun byId(id: String): Prayer =
        Prayers.all.firstOrNull { it.id == id } ?: Prayers.all.first()
}
