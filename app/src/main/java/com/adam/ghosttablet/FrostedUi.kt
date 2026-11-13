package com.adam.ghosttablet

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View

/** Static glass shading: no repeated screen captures or full-screen blur passes. */
internal object FrostedUi {
    fun glass(context: Context, radius: Int = 24, selected: Boolean = false): Drawable =
        GlassDrawable(context.resources.displayMetrics.density * radius, selected)

    fun backdrop(): Drawable = object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) {
            val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
            if (w <= 0 || h <= 0) return
            paint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xff201a35.toInt(), 0xff101523.toInt(), 0xff161221.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(bounds, paint)
            paint.shader = RadialGradient(w*.17f, h*.15f, w*.65f, intArrayOf(0x504f397a, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(bounds, paint)
            paint.shader = RadialGradient(w*.85f, h*.9f, w*.65f, intArrayOf(0x323c5a7f, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(bounds, paint)
            paint.shader = null
        }
        override fun setAlpha(alpha: Int) { paint.alpha=alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter=filter }
        @Deprecated("Drawable API") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun card(view: View, radius: Int = 24) {
        view.background = glass(view.context, radius)
        view.elevation = Ui.dp(view.context, 3).toFloat()
        view.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
    }

    private class GlassDrawable(private val radius: Float, private val selected: Boolean): Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var fill: Shader? = null
        private var edge: Shader? = null
        override fun onBoundsChange(b: Rect) {
            rect.set(b.left+.75f,b.top+.75f,b.right-.75f,b.bottom-.75f)
            val h=b.height().coerceAtLeast(1).toFloat()
            fill = LinearGradient(0f,b.top.toFloat(),b.width().toFloat(),b.top+h,
                if(selected) intArrayOf(0xd16d579c.toInt(),0xd346396e.toInt(),0xe02e2c4b.toInt())
                else intArrayOf(0xc34d4b67.toInt(),0xda292c40.toInt(),0xe2212539.toInt()),
                floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
            edge=LinearGradient(0f,b.top.toFloat(),b.width().toFloat(),b.top+h,
                intArrayOf(0xa7e9dcff.toInt(),0x3c9fafd6,0x779e92c6),null,Shader.TileMode.CLAMP)
        }
        override fun draw(c:Canvas) {
            paint.style=Paint.Style.FILL;paint.shader=fill
            c.drawRoundRect(rect,radius,radius,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f;paint.shader=edge
            c.drawRoundRect(rect,radius,radius,paint)
            paint.style=Paint.Style.FILL;paint.shader=null
        }
        override fun getOutline(outline:Outline) { outline.setRoundRect(bounds,radius) }
        override fun setAlpha(alpha:Int) { paint.alpha=alpha;invalidateSelf() }
        override fun setColorFilter(filter:ColorFilter?) { paint.colorFilter=filter;invalidateSelf() }
        @Deprecated("Drawable API") override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
