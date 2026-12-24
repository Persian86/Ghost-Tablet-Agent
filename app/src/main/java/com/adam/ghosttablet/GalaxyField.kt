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
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Ghost as points of light. The graphics chip draws them; this class only moves them. */
@SuppressLint("ViewConstructor")
internal class GalaxyField(ctx:Context,private val still:Boolean,failed:()->Unit,measured:(Int)->Unit):GLSurfaceView(ctx) {
    private val sky=Sky(still,{post(failed)},{fps->post {measured(fps)}})
    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8,8,8,0,0,0)
        preserveEGLContextOnPause=true
        setRenderer(sky)
        renderMode=RENDERMODE_WHEN_DIRTY
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(shape:GalaxyShape,text:String="",level:Float=1f) {queueEvent {sky.turn(shape,text,level)};requestRender()}
    /** The ring of light follows the cards. */
    fun ring(angle:Float,speed:Float){sky.ringAngle=angle;sky.ringSpeed=speed}
    fun loud(v:Float){sky.loud=v.coerceIn(0f,1f)}
    /** Only a run at full speed says anything about how fast the tablet can go. */
    fun measuring(on:Boolean){sky.measuring=on}

    private class Sky(private val still:Boolean,private val failed:()->Unit,private val measured:(Int)->Unit):Renderer {
        @Volatile var ringAngle=0f
        @Volatile var ringSpeed=0f
        @Volatile var loud=0f
        @Volatile var measuring=false
        private val pace=GalaxyPace()
        private val meter=GalaxyPace()
        private var layout=GalaxyLayout(1280f,800f)
        private var ready=false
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
        /** Which part of Ghost each speck belongs to; it never changes. */
        private val part=IntArray(N)
        private var ghostBefore=0f;private var ghostNow=1f

        init {
            for(i in 0 until N) {
                x[i]=r.nextFloat()*1280;y[i]=r.nextFloat()*800;pull[i]=.014f+r.nextFloat()*.03f;rand[i]=r.nextFloat()
                phase[i]=r.nextFloat()*TAU;size[i]=3.6f+r.nextFloat().pow(4)*8
            }
            val order=(0 until N).shuffled(r);val whole=GhostPart.entries.sumOf {it.share.toDouble()}.toFloat()
            var upTo=0f;var at=0
            for(g in GhostPart.entries){upTo+=g.share/whole;while(at<N && at<upTo*N)part[order[at++]]=g.ordinal}
            while(at<N)part[order[at++]]=0
        }

        fun turn(s:GalaxyShape,words:String,lit:Float) {
            level=lit
            if(s==shape && words==text)return
            val sameKind=s==shape
            shape=s;text=words;aim()
            if(sameKind)return                                   // a ticking timer only moves the digits that changed
            ghostBefore=ghostNow;ghostNow=if(s==GalaxyShape.GHOST)1f else 0f
            from=to;to=palette(s);blend=0f
            for(i in 0 until N) {
                val a=atan2(y[i]-layout.cy,x[i]-layout.cx)+1.25f;val f=(3+rand[i]*9)*layout.shape
                vx[i]+=cos(a)*f;vy[i]+=sin(a)*f
            }
        }

        private fun aim() {
            if(shape==GalaxyShape.WAVE || shape==GalaxyShape.RING)return
            if(shape==GalaxyShape.GHOST){aimGhost();return}
            val p=if(shape==GalaxyShape.TEXT)letters(text) else GalaxyShapes.points(shape)
            for(i in 0 until N) {
                val slot=if(shape==GalaxyShape.TEXT)p[i%p.size] else p[0]
                val pick=if(rand[i]<slot.share && slot.edge.isNotEmpty())slot.edge else slot.all
                if(pick.isEmpty())continue
                val at=(((rand[i]*7919f+i*.618f)%1f)*(pick.size/2)).toInt().coerceIn(0,pick.size/2-1)*2
                tx[i]=pick[at]+slot.dx;ty[i]=pick[at+1]
            }
        }

        private fun aimGhost() {
            for(g in GhostPart.entries) {
                val mine=(0 until N).filter {part[it]==g.ordinal};val dots=GalaxyShapes.ghost(g,mine.size);val count=dots.size/2
                if(count==0)continue
                val jitter=if(g==GhostPart.MIST || g==GhostPart.FILL)7f else 1.6f
                mine.forEachIndexed {k,i->
                    val at=(if(g.even)((k+.5f)/mine.size*count).toInt() else (((rand[i]*7919f+i*.618f)%1f)*count).toInt()).coerceIn(0,count-1)*2
                    tx[i]=dots[at]+(rand[i]-.5f)*jitter;ty[i]=dots[at+1]+(phase[i]/TAU-.5f)*jitter
                }
            }
        }

        private fun letters(s:String):List<GalaxyShapes.Dots> {
            val glyphs=s.take(6).map {GalaxyShapes.glyph(it)}
            val total=glyphs.sumOf {it.width.toDouble()}.toFloat()
            var at=-total/2
            val fit=min(1f,330f/max(1f,total))
            return glyphs.map {g->val mid=at+g.width/2;at+=g.width;g.moved(mid,fit)}
        }

        override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
            try {
                points=program(POINT_V,POINT_F);glow=program(GLOW_V,GLOW_F);ready=true
                pace.forget();aim()
            }catch(_:Exception){ready=false;failed()}
        }
        override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {glViewport(0,0,w,h);layout=GalaxyLayout(w.toFloat(),h.toFloat())}

        override fun onDrawFrame(gl:GL10?) {
            glClearColor(.016f,.02f,.059f,1f);glClear(GL_COLOR_BUFFER_BIT)
            if(!ready)return
            val now=System.nanoTime();val n=pace.steps(now)
            if(measuring)meter.drawn(now)?.let(measured) else meter.forgetFrames()
            if(!still)t+=n/60f
            move(n)
            drawGlow(n)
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
            levelNow+=(level-levelNow)*min(1f,.08f*n)
            val l=layout;val s=l.shape;val beat=.35f+.65f*loud
            val bob=sin(t*1.3f)*7
            val open=1-.92f*max(0f,1-abs((t+.6f)%4.3f-.12f)/.12f)          // a blink every few seconds
            val talk=if(text.isEmpty())1f else .75f+.85f*max(min(1f,loud*1.5f),.6f*abs(sin(t*9f)*sin(t*5.3f)))
            val eyeY=GhostPart.EYE_Y-150;val mouthY=GhostPart.MOUTH_Y-150
            val rot=when(shape){GalaxyShape.SUN->t*.18f;GalaxyShape.FAN->t*1.9f;else->0f};val cr=cos(rot);val sr=sin(rot)
            val amp=26+60*beat*abs(sin(t*2.1f)*sin(t*5.3f)).coerceAtLeast(.25f)
            val strength=if(shape==GalaxyShape.TEXT)2.2f else 1.25f
            for(i in 0 until N) {
                var px=l.cx+tx[i]*s;var py=l.cy+ty[i]*s
                when(shape) {
                    GalaxyShape.GHOST->{
                        var gx=tx[i];var gy=ty[i]
                        when(PARTS[part[i]].moves) {
                            'e'->gy=eyeY+(gy-eyeY)*open
                            'm'->gy=mouthY+(gy-mouthY)*talk
                            'b'->{
                                val low=max(0f,(ty[i]+10)/150f);val arm=if(ty[i]<0)((abs(tx[i])-66)/40).coerceIn(0f,1f) else 0f
                                gy+=sin(tx[i]*.045f+t*3.2f)*(7+8*loud)*low-arm*(6+sin(t*2.1f)*9)
                                gx+=(sin(t*1.6f+ty[i]*.02f)*6-ringSpeed*260)*low
                            }
                        }
                        px=l.cx+gx*s;py=l.cy+(gy+bob)*s
                    }
                    GalaxyShape.WAVE->{val u=i.toFloat()/N*2-1;val j=i%5
                        px=l.cx+u*min(l.cx-14,380*l.s);py=l.cy+sin(u*(5+j)+t*(2.2f+j*.5f)+j)*(amp-j*5)*cos(u*1.5f).pow(2)*s+(rand[i]-.5f)*12*l.s}
                    GalaxyShape.RING->{val a=phase[i]+t*(1.5f+rand[i]*1.2f);val d=(104+(rand[i]-.5f)*34+sin(a*3+t*2)*12)*s;px=l.cx+cos(a)*d;py=l.cy+sin(a)*d}
                    GalaxyShape.MUSIC->{val b=((tx[i]+150)/42).toInt();val lift=.28f+.72f*abs(sin(t*(1.7f+(b*37%5)*.32f)+b*1.9f));py=l.cy+(120-(120-ty[i])*lift)*s}
                    GalaxyShape.SUN,GalaxyShape.FAN->{px=l.cx+(tx[i]*cr-ty[i]*sr)*s;py=l.cy+(tx[i]*sr+ty[i]*cr)*s}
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
            for(i in 0 until RING) {
                val a=ringA[i]+ringAngle*TAU/6+t*.08f*ringOwn[i];val d=cos(a);val near=((d+1)/2).pow(1.6f);val sx=sin(a)
                put(l.cx+sx*(l.rx+ringOff[i]*l.s),l.orbitY+d*(l.ry+ringOff[i]*.5f*l.s)+l.drop*near,ringSize[i]*(.6f+(d+1)*.45f)*rush*2*l.s,.2f+(d+1)*.28f,(sx+1)/2,0f)
            }
            val dim=if(shape==GalaxyShape.BULB).2f+.8f*levelNow else 1f
            // How much of Ghost's own colouring shows: all of it when he's here, fading as he turns into something else.
            val own=ghostBefore+(ghostNow-ghostBefore)*blend
            for(i in 0 until N) {
                var big=size[i]*2.1f*l.shape;var bright=(.62f+.25f*sin(t*2+phase[i]))*dim
                var shade=((x[i]-l.cx)/(300*l.shape)+(y[i]-l.cy)/(420*l.shape)+.5f+sin(t*.5f)*.12f).coerceIn(0f,1f)
                if(own>0) {
                    val g=PARTS[part[i]]
                    val pearl=if(g.moves=='b')(shade-.5f)*.26f else 0f      // a breath of blue on one side, pink on the other
                    shade+=(g.shade+pearl-shade)*own;bright*=1+(g.bright-1)*own
                    big*=1+((if(g==GhostPart.MIST)g.size*4/size[i] else g.size)*.86f-1)*own
                }
                put(x[i],y[i],big,bright,shade,rand[i])
            }
            return at/STRIDE
        }

        private fun drawGlow(n:Int) {
            val aim=GLOW.getValue(shape);val k=if(still)1f else min(1f,.05f*n)
            for(i in 0..2)tint[i]+=(aim[i]-tint[i])*k
            glUseProgram(glow)
            glUniform2f(glGetUniformLocation(glow,"uView"),layout.width,layout.height)
            glUniform3f(glGetUniformLocation(glow,"uAt"),layout.cx,layout.cy,520*layout.shape)
            glUniform4f(glGetUniformLocation(glow,"uTint"),tint[0],tint[1],tint[2],.3f*(if(shape==GalaxyShape.BULB).3f+.7f*levelNow else 1f))
            val p=glGetAttribLocation(glow,"aAt")
            quad.position(0);glVertexAttribPointer(p,2,GL_FLOAT,false,0,quad);glEnableVertexAttribArray(p)
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);glDisableVertexAttribArray(p)
        }

        private fun program(v:String,f:String):Int {
            fun shader(type:Int,source:String):Int {
                val s=glCreateShader(type);glShaderSource(s,source);glCompileShader(s)
                val ok=IntArray(1);glGetShaderiv(s,GL_COMPILE_STATUS,ok,0);check(ok[0]!=0) {glGetShaderInfoLog(s)};return s
            }
            val vs=shader(GL_VERTEX_SHADER,v);val fs=shader(GL_FRAGMENT_SHADER,f)
            val p=glCreateProgram();glAttachShader(p,vs);glAttachShader(p,fs);glLinkProgram(p)
            val ok=IntArray(1);glGetProgramiv(p,GL_LINK_STATUS,ok,0);check(ok[0]!=0) {glGetProgramInfoLog(p)}
            glDeleteShader(vs);glDeleteShader(fs);return p
        }
    }

    private companion object {
        const val N=2600;const val RING=700;const val STARS=140;const val STRIDE=6
        val PARTS=GhostPart.entries.toTypedArray()
        const val TAU=(2*PI).toFloat()
        fun floats(n:Int):FloatBuffer=ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fun rgb(vararg hex:String)=FloatArray(hex.size*3).also {out->hex.forEachIndexed {i,h->val c=Color.parseColor(h)
            out[i*3]=Color.red(c)/255f;out[i*3+1]=Color.green(c)/255f;out[i*3+2]=Color.blue(c)/255f}}
        fun palette(s:GalaxyShape)=when(s) {
            GalaxyShape.GHOST->rgb("#22AAFF","#E6E2FF","#FF5F98")   // his eyes, his sheet, his cheeks
            GalaxyShape.WAVE->rgb("#FF5FA8","#FF8A5C","#FFD36B")
            GalaxyShape.RING->rgb("#6BE7FF","#8E7BFF","#6BE7FF");GalaxyShape.TEXT->rgb("#FFE08A","#FFB13D","#FF7A3D")
            GalaxyShape.BULB->rgb("#FFF7C2","#FFE25C","#FFA93D");GalaxyShape.SUN,GalaxyShape.FAN->rgb("#D8F6FF","#58CCFF","#5B7CFF")
            GalaxyShape.CAMERA->rgb("#8FE3FF","#B9A6FF","#E07BFF");GalaxyShape.MUSIC->rgb("#FFB08A","#FF6FA8","#B66BFF")
            GalaxyShape.LOCK->rgb("#C9FFD8","#4FE6A4","#3FC4E0")
        }
        val GLOW=mapOf(GalaxyShape.GHOST to rgb("#7B6BFF"),GalaxyShape.WAVE to rgb("#FF6482"),GalaxyShape.RING to rgb("#6E96FF"),
            GalaxyShape.TEXT to rgb("#FFA032"),GalaxyShape.BULB to rgb("#FFD750"),GalaxyShape.SUN to rgb("#46BEFF"),GalaxyShape.FAN to rgb("#46BEFF"),
            GalaxyShape.CAMERA to rgb("#AF96FF"),GalaxyShape.MUSIC to rgb("#FF64A0"),GalaxyShape.LOCK to rgb("#46E19B"))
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

/** What Ghost is made of, traced from the 3D character in the desktop app. Keep the two alike (core/galaxy.py there). */
internal enum class GhostPart(val share:Float,val shade:Float,val bright:Float,val size:Float,val moves:Char,val even:Boolean=false) {
    EDGE(.27f,.5f,.95f,1f,'b'),MIST(.1f,.46f,.15f,7.5f,'b',true),FILL(.28f,.5f,.55f,.9f,'b',true),FOLDS(.06f,.42f,.7f,.9f,'b'),
    RIMS(.08f,.5f,1f,.8f,'e'),IRISES(.13f,0f,1.15f,.9f,'e',true),GLINTS(.012f,.5f,1.7f,1.2f,'e'),BROWS(.018f,.5f,.95f,.8f,' '),
    CHEEKS(.04f,1f,.75f,1.1f,' ',true),SMILE(.05f,.54f,1f,.65f,'m'),TONGUE(.02f,1f,1.2f,.9f,'m');
    companion object {const val EYE_Y=64f;const val MOUTH_Y=110f}
}

/** Draws each shape once, off screen, and remembers where its dots go. Used from the drawing thread only. */
internal object GalaxyShapes {
    /** x,y pairs measured from the shape's middle. [share] is how much of the light goes to the outline. */
    class Dots(val all:FloatArray,val edge:FloatArray,val share:Float,val width:Float=0f,val dx:Float=0f) {
        fun moved(by:Float,fit:Float)=if(fit==1f)Dots(all,edge,share,width,by)
            else Dots(FloatArray(all.size) {all[it]*fit},FloatArray(edge.size) {edge[it]*fit},share,width*fit,by*fit)
    }
    private val saved=HashMap<GalaxyShape,List<Dots>>()
    private val parts=HashMap<GhostPart,FloatArray>()
    private val glyphs=HashMap<Char,Dots>()

    fun points(s:GalaxyShape)=saved.getOrPut(s) {listOf(draw(300,300,when(s){GalaxyShape.SUN->.3f;else->.45f}) {c,p,cut->paint(s,c,p,cut)})}
    /** Dots for one part of Ghost. Even parts come in an order that spreads [count] specks without clumps. */
    fun ghost(part:GhostPart,count:Int)=parts.getOrPut(part) {
        val all=draw(300,300,0f) {c,p,cut->paintGhost(part,c,p,cut)}.all
        if(!part.even)all else {
            val step=max(2f,kotlin.math.sqrt(all.size/2*4f/max(1,count)))
            (0 until all.size/2).sortedWith(compareBy({kotlin.math.floor(all[it*2+1]/step)},{all[it*2]}))
                .flatMap {listOf(all[it*2],all[it*2+1])}.toFloatArray()
        }
    }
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

    private val BODY=Path().apply {
        moveTo(84f,88f);cubicTo(82f,40f,110f,10f,150f,10f);cubicTo(190f,10f,218f,40f,216f,88f)
        cubicTo(224f,90f,238f,87f,249f,85f);cubicTo(258f,84f,262f,92f,258f,104f);cubicTo(252f,126f,232f,128f,230f,152f)
        cubicTo(230f,178f,238f,206f,243f,236f);cubicTo(238f,246f,220f,244f,200f,266f)
        cubicTo(190f,268f,178f,274f,166f,287f);cubicTo(152f,274f,144f,246f,126f,250f)
        cubicTo(120f,252f,118f,256f,116f,262f);cubicTo(98f,252f,74f,256f,60f,238f)
        cubicTo(54f,200f,78f,182f,75f,150f);cubicTo(72f,130f,50f,124f,43f,104f)
        cubicTo(40f,92f,42f,84f,50f,85f);cubicTo(62f,87f,76f,92f,84f,88f);close()
    }
    private val FOLDS=Path().apply {
        moveTo(158f,136f);cubicTo(144f,172f,152f,210f,164f,262f);moveTo(206f,146f);cubicTo(190f,186f,200f,220f,200f,252f)
        moveTo(104f,158f);cubicTo(112f,188f,104f,216f,108f,246f)
    }
    private val MOUTH=Path().apply {
        moveTo(131f,103f);quadTo(150f,110f,169f,103f);cubicTo(167f,116f,160f,122f,150f,122f);cubicTo(140f,122f,133f,116f,131f,103f);close()
    }
    private fun paintGhost(part:GhostPart,c:Canvas,p:Paint,cut:Paint) {
        val eyes=floatArrayOf(123f,177f);val y=GhostPart.EYE_Y
        when(part) {
            GhostPart.EDGE->c.drawPath(BODY,p.line(2.4f))
            GhostPart.MIST,GhostPart.FILL->{
                c.drawPath(BODY,p.solid())
                if(part==GhostPart.MIST)c.drawPath(BODY,cut.line(26f))   // big soft specks, so they start well inside the edge
                for(x in eyes)c.drawCircle(x,y,27f,cut.solid())          // the face stays clear so it reads from across the room
                c.drawPath(MOUTH,cut);c.drawPath(MOUTH,cut.line(12f));c.drawPath(FOLDS,cut.line(5f))
            }
            GhostPart.FOLDS->c.drawPath(FOLDS,p.line(2.4f))
            GhostPart.RIMS->for(x in eyes)c.drawOval(RectF(x-21,y-20,x+21,y+20),p.line(2.4f))
            GhostPart.IRISES->for(x in eyes)c.drawCircle(if(x<150)x+1 else x-1,y,10.5f,p.line(6.5f))
            GhostPart.GLINTS->for(x in eyes)c.drawCircle(x-3,y-4,2.4f,p.solid())
            GhostPart.BROWS->for(x in eyes)c.drawArc(RectF(x-12,36f,x+12,50f),225f,90f,false,p.line(2.4f))
            GhostPart.CHEEKS->for(x in floatArrayOf(109f,191f))c.drawOval(RectF(x-11,89.5f,x+11,100.5f),p.solid())
            GhostPart.SMILE->c.drawPath(MOUTH,p.line(2.4f))
            GhostPart.TONGUE->c.drawOval(RectF(142f,114.5f,158f,120.5f),p.solid())
        }
    }

    private fun paint(s:GalaxyShape,c:Canvas,p:Paint,cut:Paint) {when(s) {
        GalaxyShape.BULB->{
            val glass=Path().apply {addCircle(150f,105f,82f,Path.Direction.CW)}
            val neck=Path().apply {moveTo(93f,164f);quadTo(118f,190f,120f,212f);lineTo(180f,212f);quadTo(182f,190f,207f,164f);close()}
            c.drawPath(glass,p.solid());c.drawPath(neck,p)
            c.drawRect(120f,224f,180f,233f,p);c.drawRect(126f,241f,174f,250f,p);c.drawRect(138f,258f,162f,266f,p)
        }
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
        GalaxyShape.FAN->{
            p.solid()
            for(i in 0 until 4) {
                c.save();c.rotate(i*90f,150f,150f)
                c.drawPath(Path().apply {moveTo(150f,140f);cubicTo(80f,110f,96f,18f,150f,18f);cubicTo(196f,18f,190f,92f,150f,140f);close()},p)
                c.restore()
            }
            c.drawCircle(150f,150f,30f,cut.solid());c.drawCircle(150f,150f,20f,p)
        }
        GalaxyShape.GHOST,GalaxyShape.WAVE,GalaxyShape.RING,GalaxyShape.TEXT->c.drawCircle(150f,150f,60f,p.solid())
    }}
}
