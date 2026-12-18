package ca.thedavisons.screensaver

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import ca.thedavisons.screensaver.immich.SlideshowTransitionMode

internal class DisplayHandoff(private val overlay: ImageView) {
    private var fade: ValueAnimator? = null
    private val generations = HandoffGeneration()
    val holding get() = overlay.visibility == View.VISIBLE

    fun cover(bitmap: Bitmap) {
        generations.advance()
        fade?.cancel()
        fade = null
        overlay.setImageBitmap(bitmap)
        overlay.alpha = 1f
        overlay.translationX = 0f
        overlay.translationY = 0f
        overlay.scaleX = 1f
        overlay.scaleY = 1f
        overlay.visibility = View.VISIBLE
    }

    fun reveal(mode: SlideshowTransitionMode, millis: Long, paused: Boolean, complete: () -> Unit = {}) {
        if (!holding) { complete(); return }
        val token = generations.advance()
        fade?.cancel()
        val dx = when (mode) {
            SlideshowTransitionMode.SLIDE_LEFT -> overlay.width * .25f
            SlideshowTransitionMode.SLIDE_RIGHT -> -overlay.width * .25f
            SlideshowTransitionMode.PUSH_LEFT -> -overlay.width * .40f
            SlideshowTransitionMode.PUSH_RIGHT -> overlay.width * .40f
            else -> 0f
        }
        val dy = when (mode) {
            SlideshowTransitionMode.SLIDE_UP -> -overlay.height * .25f
            SlideshowTransitionMode.SLIDE_DOWN -> overlay.height * .25f
            else -> 0f
        }
        val zoom = when (mode) {
            SlideshowTransitionMode.CENTER_EXPAND -> .08f
            SlideshowTransitionMode.ZOOM_FADE -> -.08f
            else -> 0f
        }
        fade = ValueAnimator.ofFloat(0f,1f).apply {
            duration = millis
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                overlay.alpha = 1f - t
                overlay.translationX = dx * t
                overlay.translationY = dy * t
                overlay.scaleX = 1f + zoom * t
                overlay.scaleY = overlay.scaleX
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (generations.isCurrent(token)) {
                        clear()
                        complete()
                    }
                }
            })
            start()
            if (paused) pause()
        }
    }

    fun pause(value: Boolean) {
        fade?.let { if (value) it.pause() else if (it.isPaused) it.resume() }
    }

    fun clear() {
        generations.advance()
        val previous = fade
        fade = null
        previous?.cancel()
        overlay.visibility = View.GONE
        overlay.setImageDrawable(null)
        overlay.alpha = 1f
    }

    companion object {
        fun snapshot(view: View): Bitmap? {
            if (view.width <= 0 || view.height <= 0) return null
            val scale = minOf(1f, 960f / maxOf(view.width,view.height))
            val image = Bitmap.createBitmap((view.width*scale).toInt().coerceAtLeast(1),
                (view.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            canvas.scale(scale,scale)
            view.draw(canvas)
            return image
        }

        fun composition(host: View, image: Bitmap?, bounds: RectF?, backdrop: Bitmap?): Bitmap? {
            if (host.width <= 0 || host.height <= 0) return null
            val scale = minOf(1f,960f / maxOf(host.width,host.height))
            val still = Bitmap.createBitmap((host.width*scale).toInt().coerceAtLeast(1),
                (host.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            val canvas = Canvas(still)
            canvas.drawColor(0xff20242a.toInt())
            canvas.scale(scale,scale)
            backdrop?.let { PictureFrameBackground.drawCover(canvas,it,RectF(0f,0f,host.width.toFloat(),host.height.toFloat())) }
            if (image != null && bounds != null) {
                val rim = PictureFrameRim(5)
                rim.setBounds(bounds.left.toInt(),bounds.top.toInt(),bounds.right.toInt(),bounds.bottom.toInt())
                canvas.drawBitmap(image,null,bounds,android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                rim.draw(canvas)
            }
            return still
        }
    }
}

internal class HandoffGeneration {
    private var current = 0L

    fun advance(): Long = ++current
    fun isCurrent(token: Long): Boolean = token == current
}
