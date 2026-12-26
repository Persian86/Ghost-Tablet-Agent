package com.adam.ghosttablet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Ghost himself, and the points of light around him. The graphics chip draws them; this class only moves them. */
@SuppressLint("ViewConstructor")
/** With a [spot] he stays there and the ring of cards is left out: a page of its own, not the home screen. */
internal class GalaxyField(ctx:Context,speed:Float,spot:GalaxySpot?,failed:()->Unit,measured:(Int)->Unit):GLSurfaceView(ctx) {
    private val sky=Sky(speed,spot,{GlassArt.load(ctx.assets)},{post(failed)},{fps->post {measured(fps)}})
    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(SmoothEdges)
        preserveEGLContextOnPause=true
        setRenderer(sky)
        renderMode=RENDERMODE_WHEN_DIRTY
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(shape:GalaxyShape,text:String="",level:Float=1f) {queueEvent {sky.turn(shape,text,level)};requestRender()}
    /** What Ghost is doing: IDLE, LISTENING, THINKING or SPEAKING. */
    fun state(s:String) {queueEvent {sky.soul.state=s}}
    fun around(hat:String,weather:String,season:String,music:Boolean) {queueEvent {sky.hat=hat;sky.soul.weather=weather;sky.soul.season=season;sky.soul.music=music}}
    /** The ring of light follows the cards. */
    fun ring(angle:Float,speed:Float){sky.ringAngle=angle;sky.ringSpeed=speed}
    fun loud(v:Float){sky.loud=v.coerceIn(0f,1f)}
    /** Pictures drawn so far. */
    val drawn get()=sky.drawn
    /** Only a run at full speed says anything about how fast the tablet can go. */
    fun measuring(on:Boolean){sky.measuring=on}

    // ── Ghost can be poked, picked up and thrown ──
    fun touches(x:Float,y:Float)=!sky.still && sky.near(x,y)
    /** How lively he is: 1 is full speed, 0 keeps him still. */
    fun motion(speed:Float){sky.speed=speed;requestRender()}
    /** The light jumps outwards and comes back. */
    fun burst() {queueEvent {sky.burst()}}
    fun grab(x:Float,y:Float) {queueEvent {sky.flight.grab(x,y);sky.watch(x,y)}}
    fun drag(x:Float,y:Float) {queueEvent {sky.flight.drag(x,y)}}
    fun drop(vx:Float,vy:Float) {queueEvent {sky.drop(vx,vy)}}
    fun poke() {queueEvent {sky.poke()}}
    /** Ask for one of his tricks by name. */
    fun perform(trick:String) {queueEvent {sky.soul.perform(trick)}}
    /** He looks at whatever was touched, and may fly over to it. */
    fun look(x:Float,y:Float,visit:Boolean=false) {queueEvent {sky.watch(x,y);if(visit)sky.visit(x,y)}}

    /** Four samples for every dot of the screen where the chip can, so his outline is smooth. */
    private object SmoothEdges:EGLConfigChooser {
        override fun chooseConfig(egl:EGL10,display:EGLDisplay):EGLConfig {
            for(samples in intArrayOf(4,2,0)) {
                val want=intArrayOf(EGL10.EGL_RED_SIZE,8,EGL10.EGL_GREEN_SIZE,8,EGL10.EGL_BLUE_SIZE,8,EGL10.EGL_DEPTH_SIZE,16,EGL10.EGL_RENDERABLE_TYPE,4,
                    EGL10.EGL_SAMPLE_BUFFERS,if(samples>0)1 else 0,EGL10.EGL_SAMPLES,samples,EGL10.EGL_NONE)
                val found=arrayOfNulls<EGLConfig>(1);val count=IntArray(1)
                if(egl.eglChooseConfig(display,want,found,1,count) && count[0]>0)found[0]?.let {return it}
            }
            throw IllegalArgumentException("No suitable display mode")
        }
    }

    private class Sky(@Volatile var speed:Float,private val stand:GalaxySpot?,private val load:()->GlassArt,private val failed:()->Unit,private val measured:(Int)->Unit):Renderer {
        @Volatile var ringAngle=0f
        @Volatile var ringSpeed=0f
        @Volatile var loud=0f
        @Volatile var measuring=false
        val still get()=speed<=0f
        private val pace=GalaxyPace()
        private val meter=GalaxyPace()
        private var layout=GalaxyLayout(1280f,800f,stand)
        private var ready=false
        val soul=GlassSoul();val flight=GlassFlight()
        @Volatile var hat="none"
        private var art:GlassArt?=null
        private var last=0L
        private var wide=1;private var high=1
        /** Where he can be touched: his middle and his reach. */
        @Volatile private var spot=floatArrayOf(0f,0f,0f)
        private var points=0;private var glow=0

        private val x=FloatArray(N);private val y=FloatArray(N);private val vx=FloatArray(N);private val vy=FloatArray(N)
        private val tx=FloatArray(N);private val ty=FloatArray(N);private val pull=FloatArray(N);private val rand=FloatArray(N)
        private val phase=FloatArray(N);private val size=FloatArray(N)
        private val data=FloatArray((N+RING+STARS)*STRIDE)
        private val buffer:FloatBuffer=floats(data.size)
        private val quad:FloatBuffer=floats(8).apply {put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f));position(0)}
        private val r=Random(7)
        private val ringA=FloatArray(RING) {r.nextFloat()*TAU};private val ringOff=FloatArray(RING) {(r.nextFloat()+r.nextFloat()-1)*18}
        private val ringSize=FloatArray(RING) {1.8f+r.nextFloat().pow(3)*6};private val ringOwn=FloatArray(RING) {.8f+r.nextFloat()*.5f}
        private val starX=FloatArray(STARS) {r.nextFloat()};private val starY=FloatArray(STARS) {r.nextFloat()}

        private var shape=GalaxyShape.GHOST;private var text="";private var level=1f;private var levelNow=1f
        private var from=palette(GalaxyShape.GHOST);private var to=from;private var blend=1f
        private var tint=GLOW.getValue(GalaxyShape.GHOST).clone()
        private var t=0f
        /** How much of the light shows. It rests while Ghost has the screen to himself. */
        private var lit=0f

        init {
            for(i in 0 until N) {
                x[i]=r.nextFloat()*1280;y[i]=r.nextFloat()*800;pull[i]=.014f+r.nextFloat()*.03f;rand[i]=r.nextFloat()
                phase[i]=r.nextFloat()*TAU;size[i]=3.6f+r.nextFloat().pow(4)*8
            }
        }

        fun turn(s:GalaxyShape,words:String,bright:Float) {
            level=bright
            if(s==shape && words==text)return
            val sameKind=s==shape
            shape=s;text=words;aim()
            if(sameKind)return                                   // a ticking timer only moves the digits that changed
            if(s==GalaxyShape.GHOST)return                         // the light fades; Ghost is already there
            from=to;to=palette(s);blend=0f
            if(lit<.05f && s!=GalaxyShape.WAVE && s!=GalaxyShape.RING)for(i in 0 until N) {      // it comes from him
                val a=phase[i];val d=sqrt(rand[i])*95*flight.scale*layout.shape
                x[i]=flight.x+cos(a)*d;y[i]=flight.y+sin(a)*d*1.2f;vx[i]=0f;vy[i]=0f
            }
            for(i in 0 until N) {
                val a=atan2(y[i]-layout.cy,x[i]-layout.cx)+1.25f;val f=(3+rand[i]*9)*layout.shape
                vx[i]+=cos(a)*f;vy[i]+=sin(a)*f
            }
        }

        fun burst() {
            for(i in 0 until N) {
                val a=atan2(y[i]-layout.cy,x[i]-layout.cx);val f=(6+rand[i]*20)*layout.shape
                vx[i]+=cos(a)*f;vy[i]+=sin(a)*f
            }
        }

        private fun aim() {
            if(shape==GalaxyShape.WAVE || shape==GalaxyShape.RING || shape==GalaxyShape.GHOST)return
            val p=if(shape==GalaxyShape.TEXT)letters(text) else GalaxyShapes.points(shape)
            for(i in 0 until N) {
                val slot=if(shape==GalaxyShape.TEXT)p[i%p.size] else p[0]
                val pick=if(rand[i]<slot.share && slot.edge.isNotEmpty())slot.edge else slot.all
                if(pick.isEmpty())continue
                val at=(((rand[i]*7919f+i*.618f)%1f)*(pick.size/2)).toInt().coerceIn(0,pick.size/2-1)*2
                tx[i]=pick[at]+slot.dx;ty[i]=pick[at+1]
            }
        }

        fun near(px:Float,py:Float):Boolean {val s=spot;return s[2]>0 && abs(px-s[0])<s[2]*.8f && abs(py-s[1])<s[2]}
        fun watch(px:Float,py:Float) {
            soul.lookX=((px-flight.x)/(260*layout.s)).toDouble().coerceIn(-1.0,1.0);soul.lookY=((py-flight.y)/(260*layout.s)).toDouble().coerceIn(-1.0,1.0);soul.lookFor=2.2
        }
        fun visit(px:Float,py:Float){if(soul.state=="IDLE")flight.visit(px,py-150*layout.s,layout)}
        fun drop(vx:Float,vy:Float)=flight.drop(vx,vy,layout)
        fun poke(){soul.perform(GlassSoul.POKES.random())}

        private fun letters(s:String):List<GalaxyShapes.Dots> {
            val glyphs=s.take(6).map {GalaxyShapes.glyph(it)}
            val total=glyphs.sumOf {it.width.toDouble()}.toFloat()
            var at=-total/2
            val fit=min(1f,330f/max(1f,total))
            return glyphs.map {g->val mid=at+g.width/2;at+=g.width;g.moved(mid,fit)}
        }

        override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
            try {
                points=GlassArt.program(POINT_V,POINT_F);glow=GlassArt.program(GLOW_V,GLOW_F)
                art=(art ?: load()).also {it.prepare()};ready=true;last=0L
                pace.forget();aim()
            }catch(_:Exception){ready=false;failed()}
        }
        override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {glViewport(0,0,w,h);wide=w;high=h;layout=GalaxyLayout(w.toFloat(),h.toFloat(),stand);flight.reset()}

        @Volatile var drawn=0
        override fun onDrawFrame(gl:GL10?) {
            drawn++
            glClearColor(.016f,.02f,.059f,1f);glDepthMask(true);glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            if(!ready)return
            val now=System.nanoTime();val n=pace.steps(now)
            if(measuring)meter.drawn(now)?.let(measured) else meter.forgetFrames()
            t+=n/60f*speed
            val dt=if(last==0L)0.0 else ((now-last)/1e9).coerceIn(0.0,.1);last=now
            moveGhost(dt*speed);move(n)
            drawGlow(n)
            // Light that goes round him is drawn first; a picture made of light is drawn in front.
            val behind=shape==GalaxyShape.WAVE || shape==GalaxyShape.RING
            if(!behind)drawGhost()
            drawLight()
            if(behind)drawGhost()
        }

        private fun moveGhost(dt:Double) {
            val voice=soul.state!="IDLE"
            flight.step(dt,layout,if(voice || stand!=null)GlassFlight.Mode.CENTRE else if(shape==GalaxyShape.GHOST)GlassFlight.Mode.FREE else GlassFlight.Mode.ASIDE,soul.performing,still)
            soul.level=loud.toDouble();soul.travelX=flight.speedX;soul.travelY=flight.speedY;soul.tumble=flight.tumble
            soul.advance(if(still)0.0 else dt)
            spot=floatArrayOf(flight.x,flight.y,if(soul.presence<.5)0f else 165*size())
        }
        private fun size()=layout.shape*.92f*flight.scale
        /** With animations off he keeps still, so he makes room for the picture instead of moving aside. */
        private fun drawGhost(){if(stand!=null){val k=1-lit;if(k>.02f)art?.draw(soul,flight.x,flight.y,size()*k,wide,high,hat)} else if(!still || lit<.5f || soul.state!="IDLE")art?.draw(soul,flight.x,flight.y,size(),wide,high,hat)}

        private fun drawLight() {
            val count=fill()
            buffer.position(0);buffer.put(data,0,count*STRIDE)
            glUseProgram(points);glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE)
            glUniform2f(glGetUniformLocation(points,"uView"),layout.width,layout.height)
            glUniform3fv(glGetUniformLocation(points,"uFrom"),3,from,0);glUniform3fv(glGetUniformLocation(points,"uTo"),3,to,0)
            glUniform1f(glGetUniformLocation(points,"uBlend"),blend)
            val a=glGetAttribLocation(points,"aPoint");val b=glGetAttribLocation(points,"aLook")
            buffer.position(0);glVertexAttribPointer(a,4,GL_FLOAT,false,STRIDE*4,buffer);glEnableVertexAttribArray(a)
            buffer.position(4);glVertexAttribPointer(b,2,GL_FLOAT,false,STRIDE*4,buffer);glEnableVertexAttribArray(b)
            glDrawArrays(GL_POINTS,0,count)
            glDisableVertexAttribArray(a);glDisableVertexAttribArray(b);glDisable(GL_BLEND)
        }

        private fun move(n:Int) {
            blend=if(still)1f else min(1f,blend+n/36f)
            lit+=((if(shape==GalaxyShape.GHOST)0f else 1f)-lit)*if(still)1f else min(1f,.07f*n)
            levelNow+=(level-levelNow)*min(1f,.08f*n)
            val l=layout;val s=l.shape;val beat=.35f+.65f*loud
            val rot=if(shape==GalaxyShape.SUN)t*.18f else 0f;val cr=cos(rot);val sr=sin(rot)
            val amp=26+60*beat*abs(sin(t*2.1f)*sin(t*5.3f)).coerceAtLeast(.25f)
            val strength=if(shape==GalaxyShape.TEXT)2.2f else 1.25f
            for(i in 0 until N) {
                var px=l.cx+tx[i]*s;var py=l.cy+ty[i]*s
                when(shape) {
                    GalaxyShape.WAVE->{val u=i.toFloat()/N*2-1;val j=i%5
                        px=l.cx+u*min(l.cx-14,380*l.s);py=l.cy+sin(u*(5+j)+t*(2.2f+j*.5f)+j)*(amp-j*5)*cos(u*1.5f).pow(2)*s+(rand[i]-.5f)*12*l.s}
                    GalaxyShape.RING->{val a=phase[i]+t*(1.5f+rand[i]*1.2f);val d=(196+(rand[i]-.5f)*44+sin(a*3+t*2)*12)*s;px=l.cx+cos(a)*d;py=l.cy+sin(a)*d}
                    GalaxyShape.MUSIC->{val b=((tx[i]+150)/42).toInt();val lift=.28f+.72f*abs(sin(t*(1.7f+(b*37%5)*.32f)+b*1.9f));py=l.cy+(120-(120-ty[i])*lift)*s}
                    GalaxyShape.SUN->{px=l.cx+(tx[i]*cr-ty[i]*sr)*s;py=l.cy+(tx[i]*sr+ty[i]*cr)*s}
                    else->{}
                }
                px+=sin(t*1.7f+phase[i])*1.4f*l.s;py+=cos(t*1.4f+phase[i])*1.4f*l.s
                if(still){x[i]=px;y[i]=py} else for(q in 0 until n) {
                    vx[i]=(vx[i]+(px-x[i])*pull[i]*strength)*.84f;vy[i]=(vy[i]+(py-y[i])*pull[i]*strength)*.84f
                    x[i]+=vx[i];y[i]+=vy[i]
                }
            }
        }

        private fun fill():Int {
            val l=layout;var at=0
            fun put(px:Float,py:Float,big:Float,alpha:Float,shade:Float,order:Float) {
                data[at++]=px;data[at++]=py;data[at++]=big;data[at++]=alpha;data[at++]=shade;data[at++]=order
            }
            for(i in 0 until STARS)put(starX[i]*l.width,starY[i]*l.height,(3+i%4)*l.s,.18f+.16f*sin(t*1.4f+i),.2f,0f)
            val rush=1+min(1.5f,abs(ringSpeed)*14)
            if(stand==null)for(i in 0 until RING) {
                val a=ringA[i]+ringAngle*TAU/6+t*.08f*ringOwn[i];val d=cos(a);val near=((d+1)/2).pow(1.6f);val sx=sin(a)
                put(l.cx+sx*(l.rx+ringOff[i]*l.s),l.orbitY+d*(l.ry+ringOff[i]*.5f*l.s)+l.drop*near,ringSize[i]*(.6f+(d+1)*.45f)*rush*2*l.s,.2f+(d+1)*.28f,(sx+1)/2,0f)
            }
            val dim=if(shape==GalaxyShape.STAR).2f+.8f*levelNow else 1f
            if(lit>.01f)for(i in 0 until N)put(x[i],y[i],size[i]*2.1f*l.shape,(.62f+.25f*sin(t*2+phase[i]))*dim*lit,
                ((x[i]-l.cx)/(300*l.shape)+(y[i]-l.cy)/(420*l.shape)+.5f+sin(t*.5f)*.12f).coerceIn(0f,1f),rand[i])
            return at/STRIDE
        }

        private fun drawGlow(n:Int) {
            val aim=GLOW.getValue(shape);val k=if(still)1f else min(1f,.05f*n)
            for(i in 0..2)tint[i]+=(aim[i]-tint[i])*k
            glUseProgram(glow)
            glUniform2f(glGetUniformLocation(glow,"uView"),layout.width,layout.height)
            glUniform3f(glGetUniformLocation(glow,"uAt"),layout.cx,layout.cy,520*layout.shape)
            glUniform4f(glGetUniformLocation(glow,"uTint"),tint[0],tint[1],tint[2],.3f*(if(shape==GalaxyShape.STAR).3f+.7f*levelNow else 1f))
            val p=glGetAttribLocation(glow,"aAt")
            quad.position(0);glVertexAttribPointer(p,2,GL_FLOAT,false,0,quad);glEnableVertexAttribArray(p)
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);glDisableVertexAttribArray(p)
        }
    }

    private companion object {
        const val N=2800;const val RING=700;const val STARS=140;const val STRIDE=6
        const val TAU=(2*PI).toFloat()
        fun floats(n:Int):FloatBuffer=ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fun rgb(vararg hex:String)=FloatArray(hex.size*3).also {out->hex.forEachIndexed {i,h->val c=Color.parseColor(h)
            out[i*3]=Color.red(c)/255f;out[i*3+1]=Color.green(c)/255f;out[i*3+2]=Color.blue(c)/255f}}
        fun palette(s:GalaxyShape)=when(s) {
            GalaxyShape.GHOST->rgb("#6BE7FF","#8E7BFF","#FF7AC6")
            GalaxyShape.WAVE->rgb("#FF5FA8","#FF8A5C","#FFD36B")
            GalaxyShape.RING->rgb("#6BE7FF","#8E7BFF","#6BE7FF");GalaxyShape.TEXT->rgb("#FFE08A","#FFB13D","#FF7A3D")
            GalaxyShape.STAR->rgb("#FFF7C2","#FFE25C","#FFA93D");GalaxyShape.SUN->rgb("#D8F6FF","#58CCFF","#5B7CFF")
            GalaxyShape.CAMERA->rgb("#8FE3FF","#B9A6FF","#E07BFF");GalaxyShape.MUSIC->rgb("#FFB08A","#FF6FA8","#B66BFF")
            GalaxyShape.LOCK,GalaxyShape.TICK->rgb("#C9FFD8","#4FE6A4","#3FC4E0")
            GalaxyShape.PLAY,GalaxyShape.FLAME,GalaxyShape.HEART->rgb("#FFD08A","#FF7A5C","#FF4F8B");GalaxyShape.FILM,GalaxyShape.HOUSE->rgb("#8FE3FF","#8E7BFF","#E07BFF")
            GalaxyShape.NOTE->rgb("#FFF7C2","#FFE25C","#FFA93D");GalaxyShape.PIN->rgb("#C9FFD8","#4FE6A4","#3FC4E0")
        }
        val GLOW=mapOf(GalaxyShape.GHOST to rgb("#7B6BFF"),GalaxyShape.WAVE to rgb("#FF6482"),GalaxyShape.RING to rgb("#6E96FF"),
            GalaxyShape.TEXT to rgb("#FFA032"),GalaxyShape.STAR to rgb("#FFD750"),GalaxyShape.SUN to rgb("#46BEFF"),
            GalaxyShape.CAMERA to rgb("#AF96FF"),GalaxyShape.MUSIC to rgb("#FF64A0"),GalaxyShape.LOCK to rgb("#46E19B"),
            GalaxyShape.PLAY to rgb("#FF6E5A"),GalaxyShape.FLAME to rgb("#FF6E5A"),GalaxyShape.HEART to rgb("#FF5F8A"),GalaxyShape.FILM to rgb("#9A86FF"),GalaxyShape.HOUSE to rgb("#9A86FF"),
            GalaxyShape.NOTE to rgb("#FFD750"),GalaxyShape.PIN to rgb("#46E19B"),GalaxyShape.TICK to rgb("#46E19B"))
        const val POINT_V="""
            attribute vec4 aPoint; attribute vec2 aLook;
            uniform vec2 uView; uniform vec3 uFrom[3]; uniform vec3 uTo[3]; uniform float uBlend;
            varying vec4 vColor;
            vec3 pick(vec3 a, vec3 b, vec3 c, float u) { return u < .5 ? mix(a, b, u * 2.) : mix(b, c, u * 2. - 1.); }
            void main() {
                gl_Position = vec4(aPoint.x / uView.x * 2. - 1., 1. - aPoint.y / uView.y * 2., 0., 1.);
                gl_PointSize = aPoint.z;
                vec3 old = pick(uFrom[0], uFrom[1], uFrom[2], aLook.x);
                vec3 now = pick(uTo[0], uTo[1], uTo[2], aLook.x);
                vColor = vec4(mix(old, now, step(aLook.y, uBlend)), aPoint.w);
            }"""
        const val POINT_F="""
            precision mediump float;
            varying vec4 vColor;
            void main() {
                float d = length(gl_PointCoord - .5) * 2.;
                float core = 1. - smoothstep(.08, .3, d);
                float halo = max(0., 1. - d); halo = halo * halo * .55;
                gl_FragColor = vec4((mix(vColor.rgb, vec3(1.), core * .75) * core + vColor.rgb * halo) * vColor.a, 1.);
            }"""
        const val GLOW_V="""
            attribute vec2 aAt; uniform vec2 uView; varying vec2 vAt;
            void main() { gl_Position = vec4(aAt, 0., 1.); vAt = vec2((aAt.x + 1.) * .5 * uView.x, (1. - aAt.y) * .5 * uView.y); }"""
        const val GLOW_F="""
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vAt; uniform vec3 uAt; uniform vec4 uTint;
            void main() {
                float k = max(0., 1. - length(vAt - uAt.xy) / uAt.z);
                gl_FragColor = vec4(vec3(.016, .02, .059) + uTint.rgb * uTint.a * k * k, 1.);
            }"""
    }
}

/** Draws each shape once, off screen, and remembers where its dots go. Used from the drawing thread only. */
internal object GalaxyShapes {
    /** x,y pairs measured from the shape's middle. [share] is how much of the light goes to the outline. */
    class Dots(val all:FloatArray,val edge:FloatArray,val share:Float,val width:Float=0f,val dx:Float=0f) {
        fun moved(by:Float,fit:Float)=if(fit==1f)Dots(all,edge,share,width,by)
            else Dots(FloatArray(all.size) {all[it]*fit},FloatArray(edge.size) {edge[it]*fit},share,width*fit,by*fit)
    }
    private val saved=HashMap<GalaxyShape,List<Dots>>()
    private val glyphs=HashMap<Char,Dots>()

    fun points(s:GalaxyShape)=saved.getOrPut(s) {listOf(draw(300,300,when(s){GalaxyShape.SUN->.3f;else->.45f}) {c,p,cut->paint(s,c,p,cut)})}
    fun glyph(ch:Char)=glyphs.getOrPut(ch) {
        val pen=Paint().apply {typeface=Typeface.create("sans-serif",Typeface.BOLD);textSize=122f}
        val d=draw(140,170,.35f) {c,p,_->p.typeface=pen.typeface;p.textSize=122f;p.textAlign=Paint.Align.CENTER;c.drawText(ch.toString(),70f,128f,p)}
        Dots(d.all,d.edge,d.share,pen.measureText(ch.toString())+6)
    }

    private fun draw(w:Int,h:Int,share:Float,paint:(Canvas,Paint,Paint)->Unit):Dots {
        val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        val cut=Paint(fill).apply {xfermode=PorterDuffXfermode(PorterDuff.Mode.CLEAR)}
        paint(Canvas(b),fill,cut)
        val px=IntArray(w*h);b.getPixels(px,0,w,0,0,w,h);b.recycle()
        fun on(x:Int,y:Int)=x in 0 until w && y in 0 until h && (px[y*w+x] ushr 24)>120
        val all=ArrayList<Float>();val edge=ArrayList<Float>()
        for(y in 0 until h step 2)for(x in 0 until w step 2)if(on(x,y)) {
            all.add(x-w/2f);all.add(y-h/2f)
            if(!on(x-4,y) || !on(x+4,y) || !on(x,y-4) || !on(x,y+4)){edge.add(x-w/2f);edge.add(y-h/2f)}
        }
        return Dots(all.toFloatArray(),edge.toFloatArray(),share)
    }

    private fun Paint.line(width:Float)=apply {style=Paint.Style.STROKE;strokeWidth=width}
    private fun Paint.solid()=apply {style=Paint.Style.FILL}

    private fun paint(s:GalaxyShape,c:Canvas,p:Paint,cut:Paint) {when(s) {
        GalaxyShape.STAR->c.drawPath(Path().apply {
            for(i in 0 until 10){val a=(i*36-90)*PI.toFloat()/180;val r=if(i%2==0)136f else 62f;val px=150+cos(a)*r;val py=158+sin(a)*r;if(i==0)moveTo(px,py) else lineTo(px,py)}
            close()
        },p.solid())
        GalaxyShape.SUN->{
            c.drawCircle(150f,150f,66f,p.solid());p.line(13f)
            for(i in 0 until 12){val a=i*PI.toFloat()/6;val far=if(i%2==1)116f else 134f
                c.drawLine(150+cos(a)*92,150+sin(a)*92,150+cos(a)*far,150+sin(a)*far,p)}
        }
        GalaxyShape.CAMERA->{
            c.drawPath(Path().apply {moveTo(98f,80f);lineTo(118f,48f);lineTo(182f,48f);lineTo(202f,80f);close()},p.solid())
            c.drawRoundRect(RectF(18f,78f,282f,250f),34f,34f,p)
            c.drawCircle(150f,164f,62f,cut.solid());c.drawCircle(246f,112f,11f,cut)
            c.drawCircle(150f,164f,44f,p);c.drawCircle(134f,148f,12f,cut)
        }
        GalaxyShape.MUSIC->for(i in 0 until 7)c.drawRoundRect(RectF(8f+i*42,30f,34f+i*42,270f),13f,13f,p.solid())
        GalaxyShape.LOCK->{
            c.drawPath(Path().apply {moveTo(96f,140f);lineTo(96f,88f);arcTo(RectF(96f,34f,204f,142f),180f,180f,false);lineTo(204f,140f)},p.line(26f))
            c.drawRoundRect(RectF(54f,132f,246f,278f),32f,32f,p.solid())
            c.drawCircle(150f,192f,19f,cut.solid());c.drawRect(142f,200f,158f,242f,cut)
        }
        GalaxyShape.PLAY->{
            c.drawCircle(150f,150f,122f,p.line(18f))
            c.drawPath(Path().apply {moveTo(116f,92f);lineTo(214f,150f);lineTo(116f,208f);close()},p.solid())
        }
        GalaxyShape.FILM->{
            c.drawRoundRect(RectF(20f,60f,280f,240f),22f,22f,p.solid())
            for(i in 0 until 5) {
                c.drawRoundRect(RectF(40f+i*47,74f,66f+i*47,94f),5f,5f,cut.solid());c.drawRoundRect(RectF(40f+i*47,206f,66f+i*47,226f),5f,5f,cut)
            }
            c.drawRoundRect(RectF(44f,110f,256f,190f),10f,10f,cut)
            c.drawPath(Path().apply {moveTo(128f,120f);lineTo(182f,150f);lineTo(128f,180f);close()},p)
        }
        GalaxyShape.HOUSE->{
            c.drawPath(Path().apply {moveTo(150f,28f);lineTo(284f,148f);lineTo(244f,148f);lineTo(244f,270f);lineTo(56f,270f);lineTo(56f,148f);lineTo(16f,148f);close()},p.solid())
            c.drawRoundRect(RectF(124f,182f,176f,272f),8f,8f,cut.solid())
        }
        GalaxyShape.NOTE->{
            c.drawPath(Path().apply {moveTo(62f,26f);lineTo(188f,26f);lineTo(242f,80f);lineTo(242f,274f);lineTo(62f,274f);close()},p.solid())
            for(i in 0 until 4)c.drawRoundRect(RectF(92f,112f+i*38,if(i==3)164f else 212f,126f+i*38),7f,7f,cut.solid())
        }
        GalaxyShape.PIN->{
            c.drawPath(Path().apply {moveTo(150f,284f);cubicTo(96f,212f,58f,172f,58f,116f);cubicTo(58f,64f,98f,24f,150f,24f);cubicTo(202f,24f,242f,64f,242f,116f);cubicTo(242f,172f,204f,212f,150f,284f);close()},p.solid())
            c.drawCircle(150f,114f,36f,cut.solid())
        }
        GalaxyShape.TICK->c.drawPath(Path().apply {moveTo(48f,158f);lineTo(122f,228f);lineTo(252f,82f)},p.line(40f))
        GalaxyShape.HEART->c.drawPath(Path().apply {
            moveTo(150f,272f);cubicTo(60f,204f,22f,160f,22f,108f);cubicTo(22f,62f,56f,32f,94f,32f);cubicTo(118f,32f,138f,44f,150f,64f)
            cubicTo(162f,44f,182f,32f,206f,32f);cubicTo(244f,32f,278f,62f,278f,108f);cubicTo(278f,160f,240f,204f,150f,272f);close()
        },p.solid())
        GalaxyShape.FLAME->{
            c.drawPath(Path().apply {moveTo(158f,18f);cubicTo(170f,84f,246f,112f,246f,190f);cubicTo(246f,246f,204f,284f,150f,284f);cubicTo(96f,284f,54f,246f,54f,190f);cubicTo(54f,150f,80f,128f,92f,98f);cubicTo(106f,116f,110f,128f,118f,138f);cubicTo(142f,104f,148f,62f,158f,18f);close()},p.solid())
            c.drawPath(Path().apply {moveTo(152f,170f);cubicTo(162f,198f,192f,206f,192f,238f);cubicTo(192f,258f,174f,272f,150f,272f);cubicTo(126f,272f,108f,258f,108f,238f);cubicTo(108f,212f,140f,202f,152f,170f);close()},cut.solid())
        }
        GalaxyShape.GHOST,GalaxyShape.WAVE,GalaxyShape.RING,GalaxyShape.TEXT->c.drawCircle(150f,150f,60f,p.solid())
    }}
}
