package io.github.kevinr99089.fragmentpdf

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat

/** Reports the height of the keyboard frame by frame, whatever the keyboard and its animation. */
class KeyboardFollower(
    private val view: View,
    private val onMoved: (height: Int) -> Unit,
) : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {

    private var current: WindowInsetsAnimationCompat? = null
    private var destination = 0
    private val timeout = Runnable(::stop)

    init {
        ViewCompat.setWindowInsetsAnimationCallback(view, this)
    }

    fun onInsetsChanged(insets: WindowInsetsCompat) {
        destination = insets.keyboardHeight
        if (current == null) onMoved(destination)
    }

    override fun onPrepare(animation: WindowInsetsAnimationCompat) {
        if (animation.typeMask and WindowInsetsCompat.Type.ime() == 0) return
        current = animation
        expectStop()
    }

    override fun onProgress(
        insets: WindowInsetsCompat,
        runningAnimations: List<WindowInsetsAnimationCompat>,
    ): WindowInsetsCompat {
        if (current in runningAnimations) {
            onMoved(insets.keyboardHeight)
            expectStop()
        }
        return insets
    }

    override fun onEnd(animation: WindowInsetsAnimationCompat) {
        if (animation == current) stop()
    }

    private fun expectStop() {
        view.removeCallbacks(timeout)
        view.postDelayed(timeout, TIMEOUT_MS)
    }

    private fun stop() {
        view.removeCallbacks(timeout)
        current = null
        onMoved(destination)
    }

    private companion object {
        const val TIMEOUT_MS = 500L
    }
}

val WindowInsetsCompat.keyboardHeight: Int
    get() = getInsets(WindowInsetsCompat.Type.ime()).bottom
