// PENJELASAN FILE: Mengubah data koneksi dan kualitas posisi UWB menjadi keterangan yang mudah dibaca di layar.
package com.smartmarket.kiosk.data.uwb

import java.util.Locale

/** Label yang mudah dibaca untuk koneksi dan kualitas posisi UWB. */
fun UwbState.statusLabel(): String = when {
    !connected -> "Disconnected from UWB server"
    !tagOnline -> "UWB tag offline"
    stale -> "Stale position (not live)"
    ambiguous -> "Ambiguous position (additional anchors needed)"
    x != null && y != null -> "Position: (${fmt(x)} m, ${fmt(y)} m)"
    else -> "Position unavailable"
}

fun UwbState.qualityLabel(): String = when {
    !connected || !tagOnline -> ""
    confidence != null -> {
        val pct = (confidence * 100).toInt().coerceIn(0, 100)
        "Confidence ${pct}% · ${if (ambiguous) "ambiguous" else "valid"}"
    }
    else -> ""
}

fun UwbState.sourceLabel(): String = when (source) {
    UwbSource.REAL -> "UWB (live)"
    UwbSource.NONE -> "No UWB data"
}

fun UwbState.staleLabel(): String = if (stale) " · Stale data" else ""

private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)