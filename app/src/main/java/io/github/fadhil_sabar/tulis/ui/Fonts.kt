package io.github.fadhil_sabar.tulis.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import io.github.fadhil_sabar.tulis.R

object Fonts {
    private var uiTypeface: Typeface? = null
    private var handBoldTypeface: Typeface? = null
    private var handRegularTypeface: Typeface? = null

    fun ui(context: Context): Typeface {
        val cached = uiTypeface
        if (cached != null) return cached
        val loaded = context.resources.getFont(R.font.patrick_hand)
        uiTypeface = loaded
        return loaded
    }

    fun hand(context: Context, bold: Boolean = true): Typeface {
        return if (bold) {
            val cached = handBoldTypeface
            if (cached != null) return cached
            val base = context.resources.getFont(R.font.caveat)
            val weighted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(base, 700, false)
            } else {
                Typeface.create(base, Typeface.BOLD)
            }
            handBoldTypeface = weighted
            weighted
        } else {
            val cached = handRegularTypeface
            if (cached != null) return cached
            val base = context.resources.getFont(R.font.caveat)
            val weighted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(base, 600, false)
            } else {
                Typeface.create(base, Typeface.NORMAL)
            }
            handRegularTypeface = weighted
            weighted
        }
    }
}
