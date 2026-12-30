package io.github.kevinr99089.fragmentpdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi

class GlassSourceLayout @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
) : FrameLayout(context, attributes) {

    private val surfaces = mutableListOf<View>()

    private var contentNode: RenderNode? = null

    @get:RequiresApi(Build.VERSION_CODES.S)
    val content: RenderNode
        get() = contentNode ?: RenderNode("glass-source").also { contentNode = it }

    fun attach(surface: View) {
        surfaces += surface
    }

    fun detach(surface: View) {
        surfaces -= surface
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
            return
        }
        val content = content
        content.setPosition(0, 0, width, height)
        val recording = content.beginRecording(width, height)
        try {
            super.dispatchDraw(recording)
        } finally {
            content.endRecording()
        }
        canvas.drawRenderNode(content)
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        surfaces.forEach { if (it.isShown) it.invalidate() }
    }
}
