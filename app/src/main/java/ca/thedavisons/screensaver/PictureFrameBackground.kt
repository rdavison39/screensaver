package ca.thedavisons.screensaver

import android.graphics.*
import android.graphics.drawable.Drawable

/** Small, bounded background; no full-resolution blur or new dependencies. */
internal object PictureFrameBackground {
    fun create(source: Drawable): Bitmap {
        val w = source.intrinsicWidth.coerceAtLeast(1)
        val h = source.intrinsicHeight.coerceAtLeast(1)
        val scale = 96f / maxOf(w, h)
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val old = Rect(source.bounds)
        try {
            source.setBounds(0, 0, bw, bh)
            source.draw(Canvas(result))
        } finally { source.bounds = old }
        val pixels = IntArray(bw * bh)
        result.getPixels(pixels, 0, bw, 0, 0, bw, bh)
        val blurred = FrameBlur.apply(pixels, bw, bh)
        result.setPixels(blurred, 0, bw, 0, 0, bw, bh)
        return result
    }

    fun createPair(left: Drawable, right: Drawable, width: Int, height: Int): Bitmap {
        val scale = 96f / maxOf(width, height).coerceAtLeast(1)
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val other = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        drawCover(Canvas(result), create(left), rect)
        drawCover(Canvas(other), create(right), rect)
        val a = IntArray(w*h); val b = IntArray(w*h)
        result.getPixels(a, 0, w, 0, 0, w, h)
        other.getPixels(b, 0, w, 0, 0, w, h)
        for (i in a.indices) {
            val t = ((i % w).toFloat() / maxOf(1, w-1) * 2f - .5f).coerceIn(0f, 1f)
            var color = 0xff000000.toInt()
            for (shift in intArrayOf(16, 8, 0)) {
                val v = (((a[i] ushr shift) and 255) * (1f-t) + ((b[i] ushr shift) and 255) * t).toInt()
                color = color or (v shl shift)
            }
            a[i] = color
        }
        result.setPixels(a, 0, w, 0, 0, w, h)
        return result
    }

    fun drawCover(canvas: Canvas, bitmap: Bitmap, dst: RectF, alpha: Int = 255) {
        if (dst.width() <= 0 || dst.height() <= 0) return
        val scale = maxOf(dst.width() / bitmap.width, dst.height() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val cover = RectF(dst.centerX()-w/2, dst.centerY()-h/2, dst.centerX()+w/2, dst.centerY()+h/2)
        canvas.save()
        canvas.clipRect(dst)
        canvas.drawBitmap(bitmap, null, cover, Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha })
        canvas.restore()
    }
}

/** Fixed walnut-coloured bevel drawn above the animated slides. */
internal class PictureFrameRim(private val rim: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val b = RectF(bounds)
        val colors = intArrayOf(0xff38251b.toInt(), 0xff79563c.toInt(), 0xff62412d.toInt(), 0xffa47b53.toInt(), 0xff39271d.toInt())
        val fractions = floatArrayOf(.12f, .16f, .48f, .12f, .12f)
        var inset = 0f
        for (i in colors.indices) {
            val width = rim * fractions[i]
            paint.color = colors[i]
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width
            val offset = inset + width/2
            canvas.drawRect(b.left+offset, b.top+offset, b.right-offset, b.bottom-offset, paint)
            inset += width
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Independent of all foreground view transforms. Keep an opaque base during fades. */
internal class FixedPhotoBackground(context: android.content.Context) : android.view.View(context) {
    private var base: Bitmap? = null
    private var incoming: Bitmap? = null
    private var fraction = 0f
    private var animator: android.animation.ValueAnimator? = null

    fun show(bitmap: Bitmap, duration: Long) {
        animator?.cancel()
        if (incoming != null) base = incoming
        incoming = null
        if (base == null || duration <= 0L) { base = bitmap; invalidate(); return }
        incoming = bitmap
        fraction = 0f
        animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                if (fraction >= 1f) { base = incoming; incoming = null }
                invalidate()
            }
            start()
        }
    }

    fun targetBitmap(): Bitmap? = incoming ?: base
    fun pauseMotion() { animator?.pause() }
    fun resumeMotion() { animator?.let { if (it.isPaused) it.resume() } }

    fun clear() {
        animator?.cancel(); animator = null; base = null; incoming = null; invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val dst = RectF(0f, 0f, width.toFloat(), height.toFloat())
        base?.let { PictureFrameBackground.drawCover(canvas, it, dst) }
        incoming?.let { PictureFrameBackground.drawCover(canvas, it, dst, (fraction * 255).toInt()) }
    }
}
