package com.adam.ghosttablet

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** How much the Galaxy screens move: "full", "gentle" or "still". Android's own "remove animations" always wins. */
internal object GalaxyMotion {
    val CHOICES=listOf("full" to "Full","gentle" to "Gentle","still" to "Still")
    private fun sp(c:Context)=c.getSharedPreferences("ghost_galaxy",Context.MODE_PRIVATE)
    fun get(c:Context)=sp(c).getString("motion","full") ?: "full"
    fun set(c:Context,v:String)=sp(c).edit().putString("motion",v).apply()
    fun of(choice:String)=when(choice){"still"->0f;"gentle"->.35f;else->1f}
    fun speed(c:Context)=if(ValueAnimator.areAnimatorsEnabled())of(get(c)) else 0f
}

/** The round buttons at the edge of every Galaxy screen. The page that's open is lit; "talk" is the coloured one. */
internal object GalaxyStrip {
    fun colours()=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.parseColor("#6BE7FF"),Color.parseColor("#8E7BFF"),Color.parseColor("#FF7AC6")))
    fun build(ctx:Context,s:Float,wide:Boolean,keys:List<GalaxyKey>,here:String?=null,go:(String)->Unit)=LinearLayout(ctx).apply {
        orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        background=Ui.round(Color.rgb(18,18,42),40*s,0x33FFFFFF,1);val p=(8*s).toInt();setPadding(p,p,p,p)
        val gap=(2*s).toInt();val pad=(17*s).toInt()
        for(k in keys)addView(ImageView(ctx).apply {
            val talk=k.id=="talk"
            setImageResource(k.icon);contentDescription=k.label;setPadding(pad,pad,pad,pad);isFocusable=true;isSelected=k.id==here
            imageTintList=ColorStateList.valueOf(if(talk)Color.rgb(11,10,28) else Color.WHITE)
            if(talk)background=colours().apply {cornerRadius=30*s} else if(k.id==here)background=Ui.round(0x29FFFFFF,30*s)
            setOnClickListener {go(k.id)}
        },LinearLayout.LayoutParams((60*s).toInt(),(60*s).toInt()).apply {if(wide)setMargins(0,gap,0,gap) else setMargins(gap,0,gap,0)})
    }
}

/** The stars, with Ghost standing at his [spot]. They move only while they can be seen; [turned] hears about that. */
@SuppressLint("ViewConstructor")
internal class GalaxyStars(ctx:Context,spot:GalaxySpot,private val turned:(Boolean)->Unit={}):FrameLayout(ctx) {
    val field=GalaxyField(ctx,GalaxyMotion.speed(ctx),spot,{post {gone()}},{})
    private var on=false
    private var seen=false
    var covered=false
        set(value){field=value;power()}
    private val tick=object:Choreographer.FrameCallback {override fun doFrame(nanos:Long) {
        if(!on)return
        Choreographer.getInstance().postFrameCallback(this);this@GalaxyStars.field.requestRender()
    }}
    init {setBackgroundColor(GalaxyHome.SKY);addView(field,LayoutParams(-1,-1))}
    /** The graphics chip can't draw this: the page works the same without the stars. */
    private fun gone(){this.field.visibility=GONE}
    override fun onVisibilityAggregated(isVisible:Boolean) {super.onVisibilityAggregated(isVisible);seen=isVisible;power()}
    override fun onDetachedFromWindow() {seen=false;power();super.onDetachedFromWindow()}
    private fun power() {
        val now=seen && !covered
        if(now==on)return
        on=now
        if(on) {this.field.motion(GalaxyMotion.speed(context));this.field.onResume();Choreographer.getInstance().postFrameCallback(tick)}
        else {Choreographer.getInstance().removeFrameCallback(tick);this.field.onPause()}
        turned(on)
    }
    /** A tap on Ghost tickles him, here as on the home screen. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN)return this.field.touches(e.x,e.y)
        if(e.actionMasked==MotionEvent.ACTION_UP)this.field.poke()
        return true
    }
}

/**
 * A page with the stars behind it and Ghost standing in his [spot]. Everything is placed on the design's own 1280 by 800 grid
 * (390 by 844 when it's tall) and scaled to the screen. It draws only while it can be seen.
 */
@SuppressLint("ViewConstructor")
internal abstract class GalaxyPage(ctx:Context,private val title:String,spot:GalaxySpot,private val keys:List<GalaxyKey>,private val here:String,
                                   private val go:(String)->Unit):FrameLayout(ctx) {
    private val stars=GalaxyStars(ctx,spot) {on->showing=on;if(on)shown() else hidden()}
    protected val field get()=stars.field
    protected var s=1f;private set
    protected var wide=true;private set
    /** The page's size on the design's grid. */
    protected var w=1280f;private set
    protected var h=800f;private set
    protected var showing=false;private set

    init {setBackgroundColor(GalaxyHome.SKY);addView(stars,LayoutParams(-1,-1))}

    protected abstract fun furnish()
    protected open fun shown(){}
    protected open fun hidden(){}

    override fun onSizeChanged(newW:Int,newH:Int,oldW:Int,oldH:Int) {
        super.onSizeChanged(newW,newH,oldW,oldH)
        if(newW<=0 || newH<=0)return
        wide=newW>=newH;s=if(wide)min(newW/1280f,newH/800f) else min(newW/390f,newH/844f);w=newW/s;h=newH/s
        post {
            for(i in childCount-1 downTo 1)removeViewAt(i)
            put(words(title,if(wide)56f else 36f,Color.WHITE,true).apply {letterSpacing=-.045f;if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true},if(wide)56f else 24f,if(wide)48f else 56f,-2f,-2f)
            furnish()
            val strip=GalaxyStrip.build(context,s,wide,keys,here,go)
            addView(strip,LayoutParams(-2,-2,if(wide)Gravity.BOTTOM or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {if(wide)rightMargin=px(32f);bottomMargin=px(if(wide)40f else 28f)})
        }
    }

    protected fun px(v:Float)=if(v<0)v.toInt() else (v*s).toInt()
    protected fun put(v:View,x:Float,y:Float,width:Float,height:Float){addView(v,LayoutParams(px(width),px(height)).apply {leftMargin=px(x);topMargin=px(y)})}
    protected fun words(text:String,size:Float,color:Int=Color.WHITE,bold:Boolean=false)=TextView(context).apply {
        this.text=text;setTextSize(TypedValue.COMPLEX_UNIT_PX,size*s);setTextColor(color);typeface=if(bold)Ui.MEDIUM else Ui.REGULAR;includeFontPadding=false
    }
    protected fun glass(radius:Float):Drawable=GalaxyGlass.of(radius*s)
    /** A rounded glass button, with a picture in front of the words when it has one. */
    protected fun pill(label:String,size:Float=16f,icon:Int=0,radius:Float=24f,tap:()->Unit)=words(label,size,Color.WHITE,true).apply {
        gravity=Gravity.CENTER_VERTICAL;background=glass(radius);setPadding(px(18f),0,px(18f),0);isFocusable=true;setOnClickListener {tap()};maxLines=1
        if(icon!=0)context.getDrawable(icon)?.mutate()?.let {it.setTint(Color.WHITE);it.setBounds(0,0,px(size+4),px(size+4));setCompoundDrawables(it,null,null,null);compoundDrawablePadding=px(9f)}
    }

    /** Something else covers the whole screen, such as the night clock. */
    var covered
        get()=stars.covered
        set(value){stars.covered=value}

    companion object {
        val SOFT=Color.rgb(198,200,224)
        val DONE=Color.rgb(169,172,200)
    }
}

/** The clear glass everything in the Galaxy sits on: a little lighter than the sky, with light along its top edge. */
internal object GalaxyGlass {
    val FILL=Color.rgb(19,20,30)
    fun of(radius:Float):Drawable=object:Drawable() {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private val box=RectF()
        private var r=0f;private var edge:android.graphics.Shader?=null
        override fun onBoundsChange(b:android.graphics.Rect) {
            r=min(radius,min(b.width(),b.height())/2f)
            edge=android.graphics.LinearGradient(0f,b.top+.75f,0f,b.top+.75f+min(b.height()-1.5f,r*1.4f).coerceAtLeast(1f),0x3DFFFFFF,0x12FFFFFF,android.graphics.Shader.TileMode.CLAMP)
        }
        override fun draw(c:Canvas) {
            box.set(bounds);paint.style=Paint.Style.FILL;paint.shader=null;paint.color=FILL
            c.drawRoundRect(box,r,r,paint)
            box.inset(.75f,.75f);paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f
            paint.shader=edge
            c.drawRoundRect(box,r,r,paint)
        }
        override fun getOutline(o:android.graphics.Outline){o.setRoundRect(bounds,min(radius,bounds.height()/2f))}
        override fun setAlpha(alpha:Int){paint.alpha=alpha}
        override fun setColorFilter(f:android.graphics.ColorFilter?){paint.colorFilter=f}
        @Deprecated("Drawable API") override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
    }
}

/** An ordinary page, such as the calendar, given the Galaxy's margins and buttons. With [edge] it runs to the edges and only makes room for the buttons. */
@SuppressLint("ViewConstructor")
internal class GalaxyShell(ctx:Context,private val page:View,private val keys:List<GalaxyKey>,private val here:String,private val edge:Boolean=false,
                           private val go:(String)->Unit):FrameLayout(ctx) {
    private var strip:View?=null
    init {setBackgroundColor(GalaxyHome.SKY);addView(page,LayoutParams(-1,-1))}
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
        super.onSizeChanged(w,h,oldW,oldH)
        if(w<=0 || h<=0)return
        val wide=w>=h;val s=if(wide)min(w/1280f,h/800f) else min(w/390f,h/844f)
        post {
            page.layoutParams=LayoutParams(-1,-1).apply {
                if(edge){if(wide)rightMargin=(116*s).toInt() else bottomMargin=(112*s).toInt()}
                else if(wide)setMargins((48*s).toInt(),(40*s).toInt(),(132*s).toInt(),(20*s).toInt()) else setMargins((12*s).toInt(),(36*s).toInt(),(12*s).toInt(),(116*s).toInt())
            }
            strip?.let {removeView(it)}
            strip=GalaxyStrip.build(context,s,wide,keys,here,go).also {
                addView(it,LayoutParams(-2,-2,if(wide)Gravity.BOTTOM or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {if(wide)rightMargin=(32*s).toInt();bottomMargin=((if(wide)40 else 28)*s).toInt()})
            }
        }
    }
}

/** Dust running round the edge of a picture. It flares when the picture changes. */
@SuppressLint("ViewConstructor")
internal class GalaxyEdge(ctx:Context,private val s:Float,private val radius:Float,private val room:Float):View(ctx) {
    private val paints=COLOURS.flatMap {c->listOf(.35f,.65f,1f).map {a->Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;color=Color.argb((a*255).toInt(),Color.red(c),Color.green(c),Color.blue(c))}}}
    private val r=Random(5)
    private val at=FloatArray(COUNT) {r.nextFloat()};private val off=FloatArray(COUNT) {(r.nextFloat()+r.nextFloat()-1)};private val own=FloatArray(COUNT) {.5f+r.nextFloat()}
    private val dots=Array(paints.size) {FloatArray((COUNT/paints.size+1)*2)}
    private var track=FloatArray(0)
    private val speed=GalaxyMotion.speed(ctx)
    private var t=0f;private var last=0L;private var flare=0f
    fun flare(){flare=1f;invalidate()}
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int) {
        val path=Path().apply {addRoundRect(RectF(room,room,w-room,h-room),radius,radius,Path.Direction.CW)}
        val m=PathMeasure(path,true);val p=FloatArray(2);val n=FloatArray(2)
        // Where the edge runs, and which way is out, looked up once.
        track=FloatArray(STEPS*4);for(i in 0 until STEPS) {m.getPosTan(m.length*i/STEPS,p,n);track[i*4]=p[0];track[i*4+1]=p[1];track[i*4+2]=n[1];track[i*4+3]=-n[0]}
    }
    override fun onDraw(c:Canvas) {
        if(track.isEmpty())return
        val now=System.nanoTime();val dt=if(last==0L)0f else ((now-last)/1e9f).coerceIn(0f,.1f);last=now
        t+=dt*speed;flare=(flare-dt*1.4f).coerceAtLeast(0f)
        val wide=room*(.42f+.5f*flare)
        for(i in 0 until COUNT) {
            val k=(((at[i]+t*.018f*own[i])%1f)*STEPS).toInt().coerceIn(0,STEPS-1)*4
            val out=off[i]*wide+sin(t*1.6f+i)*s
            val set=i%paints.size;val slot=i/paints.size*2
            dots[set][slot]=track[k]+track[k+2]*out;dots[set][slot+1]=track[k+1]+track[k+3]*out
        }
        paints.forEachIndexed {i,p->p.strokeWidth=(1.4f+i%3*.9f+1.6f*flare)*s;c.drawPoints(dots[i],0,(COUNT-i+paints.size-1)/paints.size*2,p)}
        if(speed>0f || flare>0f)postInvalidateOnAnimation() else last=0L
    }
    private companion object {
        const val COUNT=900;const val STEPS=1024
        val COLOURS=listOf(0xFF6BE7FF.toInt(),0xFF8E7BFF.toInt(),0xFFFF7AC6.toInt())
    }
}
