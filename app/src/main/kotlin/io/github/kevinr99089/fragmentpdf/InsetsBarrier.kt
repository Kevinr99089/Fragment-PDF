package io.github.kevinr99089.fragmentpdf

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat

/** Prevents the content of this view from moving by itself when the keyboard opens. */
fun View.keepInsetsFromContent() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { _, _ -> WindowInsetsCompat.CONSUMED }
    val barrier = object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_STOP) {
        override fun onProgress(
            insets: WindowInsetsCompat,
            runningAnimations: List<WindowInsetsAnimationCompat>,
        ) = insets
    }
    ViewCompat.setWindowInsetsAnimationCallback(this, barrier)
}
