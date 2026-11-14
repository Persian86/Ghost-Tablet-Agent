package com.adam.ghosttablet

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/** Shaded weather artwork is cached; only drift, precipitation and sunlight animate. */
internal class FrostedWeatherSky(context:Context):BudgetAnimationView(context) {
    var covered=false
        set(value) {if(field!=value) {field=value;invalidate()}}
    var kind="clear"
        set(value) { if(field!=value) { field=value;artDirty=true;invalidate() } }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private var art:Bitmap?=null
    private var cloud:Bitmap?=null
    private var artDirty=true
    private val area=RectF()
    private val rear=RectF()
    private val start=SystemClock.elapsedRealtime()
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {super.onSizeChanged(w,h,oldw,oldh);artDirty=true;invalidate()}

    private fun buildArt() {
        val edge=min(width,height).coerceIn(1,720)
        art=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888)
        val c=Canvas(art!!);val s=edge.toFloat()
        p.alpha=255
        if(kind=="clear" || kind=="night") {
            val cx=s*.52f;val cy=s*.43f;val r=s*.22f
            p.shader=RadialGradient(cx,cy,r*1.9f,intArrayOf(if(kind=="night")0x35c3b6ff else 0x45ffe0a0,Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
            c.drawCircle(cx,cy,r*1.9f,p)
            p.shader=RadialGradient(cx-r*.25f,cy-r*.3f,r*1.3f,
                if(kind=="night") intArrayOf(0xfffaf4ff.toInt(),0xffc3bce2.toInt(),0xff655e8e.toInt())
                else intArrayOf(0xfffffae0.toInt(),0xffffdb83.toInt(),0xffc88445.toInt()),null,Shader.TileMode.CLAMP)
            c.drawCircle(cx,cy,r,p);p.shader=null
            if(kind=="night") {p.color=0x343b3655;c.drawCircle(cx+s*.06f,cy+s*.04f,s*.045f,p)}
        }
        if(kind!="clear" && kind!="night") {
            if(cloud==null)cloud=try {context.assets.open("weather/cloud.png").use {
                BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {inSampleSize=2})
            }}catch(_:Exception){null}
            val cloudArt=cloud
            if(cloudArt!=null) {
                p.shader=null;p.alpha=255
                if(kind=="storm")p.colorFilter=PorterDuffColorFilter(0xff8d9ab8.toInt(),PorterDuff.Mode.MULTIPLY)
                c.drawBitmap(cloudArt,null,RectF(0f,s*.03f,s,s*.03f+s*cloudArt.height/cloudArt.width),p)
                p.colorFilter=null
            }else {
            // Overlapping shaded lobes form a soft dimensional cloud silhouette.
            val lobes=arrayOf(floatArrayOf(.28f,.51f,.16f),floatArrayOf(.46f,.52f,.22f),
                floatArrayOf(.68f,.51f,.19f),floatArrayOf(.38f,.36f,.17f),floatArrayOf(.58f,.36f,.19f),
                floatArrayOf(.48f,.26f,.15f),floatArrayOf(.76f,.55f,.12f),floatArrayOf(.22f,.57f,.12f),
                floatArrayOf(.42f,.57f,.17f),floatArrayOf(.59f,.57f,.17f))
            val dark=kind=="storm"
            for((index,l) in lobes.withIndex()) {
                p.alpha=255
                val x=l[0]*s;val y=l[1]*s;val r=l[2]*s
                p.shader=RadialGradient(x-r*.35f,y-r*.45f,r*1.65f,
                    if(dark) intArrayOf(0xffd6d9ef.toInt(),0xff8b91b3.toInt(),0xff454c72.toInt())
                    else intArrayOf(0xfff4efff.toInt(),0xffb6b9d8.toInt(),0xff66789f.toInt()),
                    floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
                c.drawCircle(x,y,r,p)
                if(index<7) {p.shader=null;p.color=0x12ffffff;c.drawCircle(x-r*.18f,y-r*.22f,r*.62f,p)}
            }
            p.shader=null
            }
        }
        artDirty=false
    }

    override fun onDraw(c:Canvas) {
        if(covered)return
        val w=width.toFloat();val h=height.toFloat();if(w<=0 || h<=0)return
        if(artDirty)buildArt()
        val t=(SystemClock.elapsedRealtime()-start)/1000f
        val size=min(w*.96f,h*1.18f)
        val drift=WeatherMotion.frontX(t,w)
        val left=(w-size)/2+drift;val top=(h-size)*.3f+WeatherMotion.frontY(t,h)
        area.set(left,top,left+size,top+size)
        p.shader=null;p.alpha=255
        art?.let {
            if(kind!="clear" && kind!="night") {
                val back=size*.72f;val bx=(w-back)/2+WeatherMotion.backX(t,w)-w*.1f
                rear.set(bx,top-h*.07f,bx+back,top-h*.07f+back)
                p.alpha=100;c.drawBitmap(it,null,rear,p);p.alpha=255
            }
            c.drawBitmap(it,null,area,p)
        }
        if(kind=="clear") {
            val cx=area.left+size*.52f;val cy=area.top+size*.43f
            c.save();c.rotate(WeatherMotion.sunAngle(t),cx,cy)
            line.color=0xaaffdfa1.toInt();line.strokeWidth=max(1f,w*.007f)
            for(i in 0 until 8) {val a=i*PI.toFloat()/4f
                c.drawLine(cx+cos(a)*size*.29f,cy+sin(a)*size*.29f,cx+cos(a)*size*.36f,cy+sin(a)*size*.36f,line)}
            c.restore()
        }
        if(kind=="rain" || kind=="storm") {
            line.strokeWidth=max(1f,w*.005f)
            for(i in 0 until 28) {
                val phase=(t*(if(kind=="storm")1.0f else .72f)+i*.193f)%1f
                val x=w*(.2f+((i*37)%67)/100f)+drift-phase*w*.045f
                val y=h*(.60f+phase*.32f)
                line.color=Color.argb((175*(1f-phase)).toInt(),173,203,255)
                c.drawLine(x,y,x-w*.014f,y+h*.07f,line)
            }
        }
        if(kind=="snow") {
            p.color=0xccecf2ff.toInt()
            for(i in 0 until 22) {val phase=(t*.17f+i*.173f)%1f
                c.drawCircle(w*(.12f+((i*31)%76)/100f)+sin(t*.6f+i)*w*.025f,h*(.53f+phase*.43f),max(1.5f,w*.006f),p)}
        }
        if(kind=="night") {
            for(i in 0 until 9) {p.color=Color.argb((85+55*sin(t*.7f+i)).toInt(),222,222,255)
                c.drawCircle(w*(.08f+((i*17)%86)/100f),h*(.08f+((i*13)%65)/100f),max(1f,w*.003f),p)}
        }
        // Existing lifecycle/focus budget stops redraws off screen and slows in battery saver.
        nextFrame(if(powerSaving())100L else 33L)
    }
    override fun onDetachedFromWindow() { art=null;cloud=null;artDirty=true;super.onDetachedFromWindow() }
}
