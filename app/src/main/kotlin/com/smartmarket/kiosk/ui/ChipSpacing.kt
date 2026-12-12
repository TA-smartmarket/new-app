package com.smartmarket.kiosk.ui

import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.chip.Chip

/** Consistent spacing for the existing horizontal category/destination rows. */
fun Chip.applyShoppingSpacing() {
    val density = resources.displayMetrics.density
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { marginEnd = (10 * density).toInt() }
    ensureAccessibleTouchTarget((48 * density).toInt())
}
