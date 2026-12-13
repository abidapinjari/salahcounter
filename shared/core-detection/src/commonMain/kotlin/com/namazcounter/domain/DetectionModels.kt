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
    val worldLandmarks: List<Landmark>? = null,
) {
    operator fun get(index: Int): Landmark? = landmarks.getOrNull(index)
}

/** Indices in the 33-point MediaPipe pose layout. */
object PoseIndex {
    const val NOSE = 0
    const val LEFT_EYE = 2
    const val RIGHT_EYE = 5
    const val LEFT_EAR = 7
    const val RIGHT_EAR = 8
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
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
