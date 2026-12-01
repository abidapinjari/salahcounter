package com.namazcounter.domain

/** One body landmark, normalised to the image (x,y in 0..1, y grows downwards). */
data class Landmark(
    val x: Float,
    val y: Float,
    val z: Float = 0f,
    val visibility: Float = 1f,
)

/** A single pose estimate using the 33-point MediaPipe layout. */
class PoseFrame(
    val landmarks: List<Landmark>,
    val timestampMs: Long,
) {
    operator fun get(index: Int): Landmark? = landmarks.getOrNull(index)
}

/** Indices in the 33-point MediaPipe pose layout. */
object PoseIndex {
    const val NOSE = 0
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27
    const val RIGHT_ANKLE = 28
    const val COUNT = 33
}

enum class Posture(val label: String) {
    UNKNOWN("Searching…"),
    QIYAM("Qiyam (standing)"),
    RUKU("Ruku (bowing)"),
    SAJDA("Sajda (prostration)"),
    JALSA("Jalsa (sitting)"),
}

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
