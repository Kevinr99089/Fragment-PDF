package io.github.kevinr99089.fragmentpdf

import android.annotation.SuppressLint
import android.graphics.drawable.InsetDrawable
import com.google.android.material.loadingindicator.LoadingIndicator
import com.google.android.material.shape.MaterialShapes

/** Shows a still shape instead of an arrow when animations are turned off. */
@SuppressLint("RestrictedApi")
fun LoadingIndicator.useStillShapeWithoutAnimations() {
    val margin = (containerWidth - indicatorSize) / 2
    val shape = MaterialShapes.createShapeDrawable(MaterialShapes.SOFT_BURST)
    drawable.staticDummyDrawable = InsetDrawable(shape, margin)
}
