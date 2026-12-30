package io.github.kevinr99089.fragmentpdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation

class GlassLayout @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
) : FrameLayout(context, attributes) {

    private val location = IntArray(2)
    private val sourceLocation = IntArray(2)
    private var tint = 0
    private var cornerRadius = 0f

    private var blurNode: RenderNode? = null

    var source: GlassSourceLayout? = null
        set(value) {
            field?.detach(this)
            field = value
            value?.attach(this)
            invalidate()
        }

    init {
        context.withStyledAttributes(attributes, R.styleable.GlassLayout) {
            tint = getColor(R.styleable.GlassLayout_glassTint, 0)
            cornerRadius = getDimension(R.styleable.GlassLayout_glassCornerRadius, 0f)
        }
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val source = source
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated && source != null) {
            drawBlurred(source, canvas)
            canvas.drawColor(tint)
        } else {
            canvas.drawColor(ColorUtils.setAlphaComponent(tint, FALLBACK_ALPHA))
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun drawBlurred(source: GlassSourceLayout, canvas: Canvas) {
        val blur = blurNode ?: createBlur().also { blurNode = it }
        getLocationInWindow(location)
        source.getLocationInWindow(sourceLocation)
        val offsetX = sourceLocation[0] - location[0]
        val offsetY = sourceLocation[1] - location[1]
        val top = offsetY.coerceIn(0, height)
        val blurWidth = (width + DOWNSCALE - 1) / DOWNSCALE
        val blurHeight = (height - top + DOWNSCALE - 1) / DOWNSCALE
        if (blurWidth == 0 || blurHeight == 0) return
        blur.setPosition(0, 0, blurWidth, blurHeight)
        val recording = blur.beginRecording(blurWidth, blurHeight)
        try {
            recording.scale(1f / DOWNSCALE, 1f / DOWNSCALE)
            recording.translate(offsetX.toFloat(), (offsetY - top).toFloat())
            recording.drawRenderNode(source.content)
        } finally {
            blur.endRecording()
        }
        canvas.withTranslation(y = top.toFloat()) {
            scale(DOWNSCALE.toFloat(), DOWNSCALE.toFloat())
            drawRenderNode(blur)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun createBlur(): RenderNode {
        val radius = resources.getDimension(R.dimen.glass_blur_radius) / DOWNSCALE
        return RenderNode("glass").apply {
            setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }
    }

    private companion object {
        const val DOWNSCALE = 4
        const val FALLBACK_ALPHA = 242
    }
}
