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
            paint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xff000000.toInt(), 0xff000000.toInt(), 0xff000000.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(bounds, paint)
            paint.shader = RadialGradient(w*.17f, h*.15f, w*.65f, intArrayOf(0x00000000, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(bounds, paint)
            paint.shader = RadialGradient(w*.85f, h*.9f, w*.65f, intArrayOf(0x00000000, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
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
                if(Ui.galaxy) (if(selected) intArrayOf(0xff2d2660.toInt(),0xff272153.toInt(),0xff221d49.toInt()) else intArrayOf(0xff171829.toInt(),0xff131421.toInt(),0xff11121d.toInt()))
                else if(selected) intArrayOf(0xff33240f.toInt(),0xff2b1e0c.toInt(),0xff22180a.toInt())
                else intArrayOf(0xff111115.toInt(),0xff0e0e11.toInt(),0xff0c0c0f.toInt()),
                floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
            edge=LinearGradient(0f,b.top.toFloat(),b.width().toFloat(),b.top+h,
                if(Ui.galaxy) (if(selected) intArrayOf(0xffb9a6ff.toInt(),0x998e7bff.toInt(),0x998e7bff.toInt()) else intArrayOf(0x3dffffff,0x14ffffff,0x14ffffff))
                else if(selected) intArrayOf(0xccffb347.toInt(),0x66ffb347,0x99ffb347.toInt()) else intArrayOf(0xff26262d.toInt(),0xff1f1f25.toInt(),0xff1f1f25.toInt()),null,Shader.TileMode.CLAMP)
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
