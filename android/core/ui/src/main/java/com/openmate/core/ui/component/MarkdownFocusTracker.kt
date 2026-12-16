package com.openmate.core.ui.component

import android.widget.TextView
import java.lang.ref.WeakReference

object MarkdownFocusTracker {
    @Volatile
    private var focusedView: WeakReference<TextView>? = null

    fun track(view: TextView) {
        view.setOnFocusChangeListener { v, hasFocus ->
            val textView = v as? TextView ?: return@setOnFocusChangeListener
            if (hasFocus) {
                focusedView = WeakReference(textView)
            } else if (focusedView?.get() === textView) {
                focusedView = null
            }
        }
    }

    fun clearFocused() {
        val view = focusedView?.get() ?: return
        focusedView = null
        if (view.isFocused) {
            view.clearFocus()
        }
    }
}
