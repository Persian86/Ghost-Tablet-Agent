package com.adam.ghosttablet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.os.SystemClock
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The round camera view with a ring of marks around it that light up as each side of the face is seen. Always square. */
internal class FaceRing(c:Context,preview:View):FrameLayout(c) {
    private val marks=FloatArray(COUNT)
    private var ring=BooleanArray(FaceScan.PARTS)
    private var aim:Int?=null
    private var finishedAt=0L
    private var drawnAt=0L
    private val calm=android.provider.Settings.Global.getFloat(c.contentResolver,android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;style=Paint.Style.STROKE}
    private val tick=Path();private val part=Path();private val measure=PathMeasure()
    private val hole=FrameLayout(c).apply {
        clipToOutline=true
        outlineProvider=object:ViewOutlineProvider(){override fun getOutline(v:View,o:Outline){o.setOval(0,0,v.width,v.height)}}
        setBackgroundColor(Ui.SURFACE);addView(preview,LayoutParams(-1,-1))
    }
    init {setWillNotDraw(false);addView(hole);contentDescription="Camera"}

    fun show(lit:BooleanArray,towards:Int?) {ring=lit;aim=towards;invalidate()}
    fun finish() {ring=BooleanArray(FaceScan.PARTS){true};aim=null;finishedAt=SystemClock.uptimeMillis();invalidate()}

    override fun onMeasure(w:Int,h:Int) {
        val s=min(MeasureSpec.getSize(w),MeasureSpec.getSize(h));val inner=(s*.80f).toInt()
        setMeasuredDimension(s,s);hole.measure(MeasureSpec.makeMeasureSpec(inner,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(inner,MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        val pad=(width-hole.measuredWidth)/2;hole.layout(pad,pad,width-pad,height-pad)
        val s=width.toFloat();tick.rewind();tick.moveTo(s*.37f,s*.51f);tick.lineTo(s*.465f,s*.60f);tick.lineTo(s*.64f,s*.41f);measure.setPath(tick,false)
    }
    override fun dispatchDraw(c:Canvas) {
        super.dispatchDraw(c)
        val now=SystemClock.uptimeMillis();val dt=if(drawnAt==0L)16f else (now-drawnAt).coerceIn(1,50).toFloat();drawnAt=now
        val mid=width/2f;val from=width*.425f;var moving=false
        for(i in 0 until COUNT) {
            // part 0 is to the right; angles go round through the top
            val p=((i+PER/2)/PER)%FaceScan.PARTS
            val want=if(ring[p])1f else if(aim==p).45f else 0f
            if(marks[i]!=want){marks[i]=if(calm)want else marks[i]+(want-marks[i]).coerceIn(-dt/180f,dt/180f);moving=true}
            val m=marks[i];val a=i*2*PI/COUNT
            line.strokeWidth=width*(.0075f+.003f*m)
            line.color=if(ring[p] && m>.4f)GREEN else android.graphics.Color.argb((70+150*m).toInt().coerceIn(0,255),200,215,255)
            val to=from+width*(.022f+.030f*m);val x=cos(a).toFloat();val y=-sin(a).toFloat()
            c.drawLine(mid+x*from,mid+y*from,mid+x*to,mid+y*to,line)
        }
        if(finishedAt>0) {
            val k=if(calm)1f else ((now-finishedAt-250)/420f).coerceIn(0f,1f)
            line.style=Paint.Style.FILL;line.color=android.graphics.Color.argb((150*k).toInt(),5,8,24);c.drawCircle(mid,mid,width*.40f,line);line.style=Paint.Style.STROKE
            part.rewind();measure.getSegment(0f,measure.length*k,part,true);line.color=GREEN;line.strokeWidth=width*.035f;line.strokeJoin=Paint.Join.ROUND;c.drawPath(part,line)
            if(k<1f)moving=true
        }
        if(moving)postInvalidateOnAnimation() else drawnAt=0
    }
    private companion object {const val PER=9;const val COUNT=PER*FaceScan.PARTS;val GREEN=0xFF4FE6A4.toInt()}
}
