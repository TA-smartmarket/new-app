// PENJELASAN FILE: Mengubah koordinat UWB ke bidang gambar dengan sumbu layar Y ke bawah.
package com.smartmarket.kiosk.ui

/** Koordinat lokal (meter) pada kanvas; null berarti posisi tidak aman digambar. */
internal fun proyeksiUwb(
    x: Float, y: Float, width: Float, height: Float, originX: Float, originY: Float,
): Pair<Float, Float>? {
    if (!listOf(x, y, width, height, originX, originY).all { it.isFinite() }) return null
    if (width <= 0f || height <= 0f) return null
    val localX = x - originX
    val localY = y - originY
    if (localX !in 0f..width || localY !in 0f..height) return null
    return localX to (height - localY)
}
