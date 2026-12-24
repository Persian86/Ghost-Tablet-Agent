package com.adam.ghosttablet

import android.content.res.AssetManager
import android.opengl.GLES20.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws Ghost: night-sky glass with slow clouds of colour inside. His sheet is the desktop app's 3D model, and the shaders
 * at the bottom are that app's own (core/assets/ghost), so he looks and folds the same. Used from the drawing thread only.
 */
internal class GlassArt(sheet:ByteArray) {
    private val corners:Int;private val indices:Int
    private val body:FloatBuffer;private val order:ShortBuffer
    private var glass=0;private var eyes=0;private var lips=0;private var brows=0;private var plain=0
    private val buffers=IntArray(2)
    private val dome=dome();private val card=floats(floatArrayOf(-50f,-50f,0f,0f,0f,1f,50f,-50f,0f,0f,0f,1f,-50f,50f,0f,0f,0f,1f,50f,50f,0f,0f,0f,1f))
    private val shapes=Shape.entries.associateWith {solid(it)}
    private val spots=HashMap<Int,HashMap<String,Int>>()
    private var width=1f;private var height=1f;private var atX=0f;private var atY=0f;private var zoom=1f;private var shown=1f

    init {
        val b=ByteBuffer.wrap(sheet).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getInt()==0x314F4847) {"Ghost's sheet is damaged"}
        corners=b.getInt();indices=b.getInt()
        body=floats(FloatArray(corners*7) {b.getFloat()})
        order=ByteBuffer.allocateDirect(indices*2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {repeat(indices) {put(b.getShort())};position(0)}
    }

    /** Call whenever the drawing surface is new. */
    fun prepare() {
        spots.clear()
        glass=program(GLASS_V,GLASS_F);eyes=program(FACE_V,EYE_F);lips=program(FACE_V,MOUTH_F);brows=program(FACE_V,BROW_F);plain=program(FACE_V,PLAIN_F)
        glGenBuffers(2,buffers,0)
        glBindBuffer(GL_ARRAY_BUFFER,buffers[0]);glBufferData(GL_ARRAY_BUFFER,corners*28,body,GL_STATIC_DRAW)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,buffers[1]);glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices*2,order,GL_STATIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER,0);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,0)
    }

    /** [x],[y] is his middle on a screen [w] by [h]; at [zoom] 1 he is about 340 tall. */
    fun draw(g:GlassSoul,x:Float,y:Float,zoom:Float,w:Int,h:Int,hat:String) {
        if(g.presence<=.004)return
        width=w.toFloat();height=h.toFloat();atX=x;atY=y;this.zoom=zoom;shown=g.presence.toFloat()
        val time=(g.seconds%(24*2*PI/1.5)).toFloat()
        val him=Place().move(g.x,g.y,0.0).turn(g.pitch,g.yaw,g.roll).size(g.wide,g.tall,g.fit)
        val head=him.copy().move(0.0,55.0,0.0).turn(g.headPitch,g.headTurn,g.motion.headTilt).move(0.0,-55.0,0.0)

        glEnable(GL_DEPTH_TEST);glDepthFunc(GL_LEQUAL);glDepthMask(true)
        glEnable(GL_BLEND);glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA)
        glEnable(GL_CULL_FACE);glCullFace(GL_BACK);glFrontFace(FRONT)

        // ── the sheet: first where it is, then its colour, so folds behind folds don't show through ──
        use(glass,him.copy().size(100.0,100.0,100.0))
        set(glass,"clothTime",time);set(glass,"leftArm",g.leftArm);set(glass,"rightArm",g.rightArm)
        set(glass,"clothLagX",g.motion.lagX);set(glass,"clothLagZ",g.motion.lagZ)
        set(glass,"flutterX",g.motion.flutterX);set(glass,"flutterZ",g.motion.flutterZ);set(glass,"flutterLift",g.motion.flutterLift)
        set(glass,"headTurn",g.headTurn);set(glass,"headTilt",g.motion.headTilt);set(glass,"headPitch",g.headPitch)
        set(glass,"restBlend",g.mind.rest);set(glass,"starEnergy",g.glow)
        glBindBuffer(GL_ARRAY_BUFFER,buffers[0]);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,buffers[1])
        val a=attribute(glass,"aPlace");val b=attribute(glass,"aFacing");val c=attribute(glass,"aDown")
        glVertexAttribPointer(a,3,GL_FLOAT,false,28,0);glVertexAttribPointer(b,3,GL_FLOAT,false,28,12);glVertexAttribPointer(c,1,GL_FLOAT,false,28,24)
        for(i in intArrayOf(a,b,c))glEnableVertexAttribArray(i)
        glColorMask(false,false,false,false);glDrawElements(GL_TRIANGLES,indices,GL_UNSIGNED_SHORT,0)
        glColorMask(true,true,true,true);glDrawElements(GL_TRIANGLES,indices,GL_UNSIGNED_SHORT,0)
        for(i in intArrayOf(a,b,c))glDisableVertexAttribArray(i)
        glBindBuffer(GL_ARRAY_BUFFER,0);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,0)

        // ── his face ──
        for(side in intArrayOf(-1,1)) {
            val eye=head.copy().move(side*30.5,83+g.surprise*1.5,60.0).turn(-6.0,side*8.0,-side*(4+g.worried*5))
            use(plain,eye.copy().move(0.0,0.0,-2.0).size(.473,.418,.055));colour(plain,.42f,.41f,.47f,0f);dome.draw(plain)
            use(eyes,eye.copy().size(.466,.40*(1+g.surprise*.14),.105))
            set(eyes,"eyeBlink",g.blink);set(eyes,"eyeRest",g.mind.rest);set(eyes,"eyeJoy",g.joy);set(eyes,"eyeCurious",g.curious)
            set(eyes,"eyeSkeptic",g.skeptic);set(eyes,"eyeSide",side.toFloat());set(eyes,"pupilX",g.gazeX/15);set(eyes,"pupilY",g.gazeY/19)
            dome.draw(eyes)
            glDepthMask(false);glDisable(GL_CULL_FACE)
            use(brows,eye.copy().move(-side*g.worried*1.2,28+g.surprise*4+g.curious*(if(side<0)3 else -1),-10.0).turn(6.0,-side*8.0,side*(g.worried*18-g.curious*12)).size(.36,.13,1.0))
            quad(brows)
            glDepthMask(true);glEnable(GL_CULL_FACE)
        }
        glDepthMask(false);glDisable(GL_CULL_FACE)
        use(lips,head.copy().move(0.0,29.0,69.0).size(.76,.46,1.0))
        set(lips,"isSpeaking",if(g.smiling)0f else 1f);set(lips,"mouthOpening",g.mouthOpen);set(lips,"mouthWidth",g.mouthWide)
        set(lips,"expressionKind",if(g.tongue)0f else 1f)
        set(lips,"formWidth",g.lips[0]);set(lips,"formHeight",g.lips[1]);set(lips,"formCurve",g.lips[2]);set(lips,"formOffset",g.lips[3]);set(lips,"formGrin",g.lips[4]);set(lips,"formKiss",g.lips[5])
        quad(lips)
        glDepthMask(true);glEnable(GL_CULL_FACE)

        // ── what he wears and holds ──
        val low=head.copy().move(0.0,-9.0,0.0)                    // so a hat rests on his head
        for(p in HATS[hat].orEmpty())piece(low,p,0f)
        if(g.pose.kiss>.1)piece(him,Piece(Shape.BALL,12+g.pose.kiss*34,-2+g.pose.kiss*18,72.0,.06,.06,.025,PINK),1f)
        if(g.reading>.01) {
            val book=him.copy().move(0.0,-14.0,112.0).turn(-24.0,0.0,0.0).size(g.reading,g.reading,g.reading)
            for(p in BOOK)piece(book,p,1f)
        }
        if(g.juggle>.01)for(i in 0..2) {
            val t=g.progress*PI*14+i*PI*2/3;val s=.27*g.juggle
            piece(him.copy().move(0.0,126.0,100.0),Piece(Shape.BALL,sin(t)*58,abs(sin(t*.5+i))*60*g.juggle-6,0.0,s,s,s,BALLS[i]),1f)
        }
        glDisable(GL_CULL_FACE);glDisable(GL_DEPTH_TEST);glDisable(GL_BLEND)
    }

    /** Darkened to suit the glass, as on the desktop; [shine] adds a rim of light to things he holds. */
    private fun piece(on:Place,p:Piece,shine:Float) {
        use(plain,on.copy().move(p.x,p.y,p.z).turn(0.0,p.turnY,p.turnZ).size(p.w,p.h,p.d))
        val r=(p.rgb shr 16 and 255)/255f;val g=(p.rgb shr 8 and 255)/255f;val b=(p.rgb and 255)/255f
        val k=if(shine>0).34f else .20f
        colour(plain,(r*k+.02f).pow22(),(g*k+.02f).pow22(),(b*(k+.02f)+.05f).pow22(),shine);glUniform3f(find(plain,"rim"),r.pow22(),g.pow22(),b.pow22())
        shapes.getValue(p.shape).draw(plain)
    }
    private fun Float.pow22()=Math.pow(toDouble(),2.2).toFloat()

    // ── small helpers ──
    private fun use(p:Int,m:Place) {
        glUseProgram(p);glUniformMatrix4fv(find(p,"uModel"),1,false,m.m,0)
        glUniform4f(find(p,"uPlace"),atX,atY,zoom,shown);glUniform2f(find(p,"uView"),width,height)
    }
    private fun find(p:Int,n:String)=spots.getOrPut(p) {HashMap()}.getOrPut(n) {glGetUniformLocation(p,n)}
    private fun attribute(p:Int,n:String)=glGetAttribLocation(p,n)
    private fun set(p:Int,n:String,v:Float)=glUniform1f(find(p,n),v)
    private fun set(p:Int,n:String,v:Double)=glUniform1f(find(p,n),v.toFloat())
    private fun colour(p:Int,r:Float,g:Float,b:Float,shine:Float){glUniform3f(find(p,"colour"),r,g,b);set(p,"shine",shine)}
    private fun quad(p:Int) {
        val a=attribute(p,"aPlace");val b=attribute(p,"aFacing")
        card.position(0);glVertexAttribPointer(a,3,GL_FLOAT,false,24,card);glEnableVertexAttribArray(a)
        if(b>=0){card.position(3);glVertexAttribPointer(b,3,GL_FLOAT,false,24,card);glEnableVertexAttribArray(b)}
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);glDisableVertexAttribArray(a);if(b>=0)glDisableVertexAttribArray(b)
    }
    private inner class Mesh(points:List<Float>) {
        private val count=points.size/6;private val data=floats(points.toFloatArray())
        fun draw(p:Int) {
            val a=attribute(p,"aPlace");val b=attribute(p,"aFacing")
            data.position(0);glVertexAttribPointer(a,3,GL_FLOAT,false,24,data);glEnableVertexAttribArray(a)
            if(b>=0){data.position(3);glVertexAttribPointer(b,3,GL_FLOAT,false,24,data);glEnableVertexAttribArray(b)}
            glDrawArrays(GL_TRIANGLES,0,count);glDisableVertexAttribArray(a);if(b>=0)glDisableVertexAttribArray(b)
        }
    }

    enum class Shape {BALL,BOX,CONE,TUBE}
    class Piece(val shape:Shape,val x:Double,val y:Double,val z:Double,val w:Double,val h:Double,val d:Double,val rgb:Int,val turnZ:Double=0.0,val turnY:Double=0.0)

    /** The front half of a ball: an eye. */
    private fun dome():Mesh {
        val out=ArrayList<Float>();val rings=8;val slices=40
        fun put(r:Int,s:Int){val d=sin(r*PI/2/rings);val a=s*2*PI/slices;val n=doubleArrayOf(cos(a)*d,sin(a)*d,cos(r*PI/2/rings));for(v in n)out+=(v*50).toFloat();for(v in n)out+=v.toFloat()}
        for(r in 0 until rings)for(s in 0 until slices){put(r,s);put(r+1,s);put(r+1,s+1);put(r,s);put(r+1,s+1);put(r,s+1)}
        return Mesh(out)
    }
    /** Basic shapes, 100 across. Balls, boxes and tubes sit round their middle; a cone stands on its base. */
    private fun solid(shape:Shape):Mesh {
        val out=ArrayList<Float>()
        fun p(x:Double,y:Double,z:Double,nx:Double,ny:Double,nz:Double){for(v in doubleArrayOf(x,y,z,nx,ny,nz))out+=v.toFloat()}
        if(shape==Shape.BOX) {
            for(axis in 0..2)for(way in intArrayOf(-1,1)) {
                val c=arrayOf(-1 to -1,1 to -1,1 to 1,-1 to -1,1 to 1,-1 to 1)
                for((u,v) in if(way>0)c.toList() else c.reversed()) {
                    val q=DoubleArray(3);q[axis]=way*50.0;q[(axis+1)%3]=u*50.0;q[(axis+2)%3]=v*50.0
                    val n=DoubleArray(3);n[axis]=way.toDouble();p(q[0],q[1],q[2],n[0],n[1],n[2])
                }
            }
            return Mesh(out)
        }
        // everything else is a line spun round the middle: distance out, height, and which way it faces
        val line=when(shape) {
            Shape.BALL->(0..14).map {val a=PI*it/14;doubleArrayOf(sin(a)*50,cos(a)*50,sin(a),cos(a))}
            Shape.CONE->listOf(doubleArrayOf(0.0,100.0,.894,.447),doubleArrayOf(50.0,0.0,.894,.447),doubleArrayOf(50.0,0.0,.0,-1.0),doubleArrayOf(0.0,0.0,.0,-1.0))
            else->listOf(doubleArrayOf(0.0,50.0,.0,1.0),doubleArrayOf(50.0,50.0,.0,1.0),doubleArrayOf(50.0,50.0,1.0,.0),doubleArrayOf(50.0,-50.0,1.0,.0),doubleArrayOf(50.0,-50.0,.0,-1.0),doubleArrayOf(0.0,-50.0,.0,-1.0))
        }
        val slices=32
        for(i in 0 until line.size-1)for(s in 0 until slices) {
            fun put(k:Int,q:Int){val l=line[k];val a=q*2*PI/slices;p(cos(a)*l[0],l[1],-sin(a)*l[0],cos(a)*l[2],l[3],-sin(a)*l[2])}
            put(i,s);put(i+1,s);put(i+1,s+1);put(i,s);put(i+1,s+1);put(i,s+1)
        }
        return Mesh(out)
    }

    /** A place, turn and size in his world: x right, y up, z towards you. */
    private class Place(val m:FloatArray=floatArrayOf(1f,0f,0f,0f,0f,1f,0f,0f,0f,0f,1f,0f,0f,0f,0f,1f)) {
        fun copy()=Place(m.clone())
        fun move(x:Double,y:Double,z:Double)=apply {for(r in 0..2)m[12+r]+=(m[r]*x+m[4+r]*y+m[8+r]*z).toFloat()}
        fun size(x:Double,y:Double,z:Double)=apply {for(r in 0..2){m[r]*=x.toFloat();m[4+r]*=y.toFloat();m[8+r]*=z.toFloat()}}
        /** Nod, turn and tilt in degrees, in the order Qt uses. */
        fun turn(nod:Double,turn:Double,tilt:Double)=apply {spin(turn,8,0);spin(nod,4,8);spin(tilt,0,4)}
        private fun spin(degrees:Double,a:Int,b:Int) {
            if(degrees==0.0)return
            val c=cos(degrees*PI/180).toFloat();val s=sin(degrees*PI/180).toFloat()
            for(r in 0..2){val p=m[a+r];val q=m[b+r];m[a+r]=p*c+q*s;m[b+r]=q*c-p*s}
        }
    }

    companion object {
        private const val FRONT=0x0901                       // corners go anticlockwise
        fun load(assets:AssetManager)=GlassArt(assets.open("ghost/sheet.bin").use {it.readBytes()})
        private fun floats(v:FloatArray):FloatBuffer=ByteBuffer.allocateDirect(v.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {put(v);position(0)}
        private const val DARK=0x241B35;private const val WHITE=0xFFFAFA;private const val RED=0xD6354E;private const val PINK=0xF6ADCA;private const val GREEN=0x36AC70
        private const val GOLD=0xFFD46B;private const val RAIN=0xF3C96D;private const val STRAW=0xE9D4AD;private const val KNIT=0xC9BCFF;private const val BAND=0x81749A
        private val BALLS=intArrayOf(0xFF7A59,0xFFD166,0x4CC9F0)
        private fun ball(x:Double,y:Double,z:Double,w:Double,h:Double,d:Double,c:Int,tz:Double=0.0)=Piece(Shape.BALL,x,y,z,w,h,d,c,tz)
        private fun tube(y:Double,w:Double,h:Double,d:Double,c:Int)=Piece(Shape.TUBE,0.0,y,0.0,w,h,d,c)
        private fun cone(y:Double,w:Double,h:Double,d:Double,c:Int,tz:Double=0.0)=Piece(Shape.CONE,0.0,y,0.0,w,h,d,c,tz)
        private fun petals(n:Int,c:Int,middle:Int)=(0 until n).map {val a=it*6.283/n;ball(43+cos(a)*8,124+sin(a)*8,28.0,.16,.16,.05,c)}+ball(43.0,124.0,31.0,.08,.08,.05,middle)
        private val BOOK=listOf(Piece(Shape.BOX,-28.0,0.0,0.0,.56,.74,.04,0x73408F,turnY=16.0),Piece(Shape.BOX,28.0,0.0,0.0,.56,.74,.04,0x73408F,turnY=-16.0),
            Piece(Shape.BOX,-26.0,0.0,3.0,.51,.68,.04,0xF3EAD8,turnY=16.0),Piece(Shape.BOX,26.0,0.0,3.0,.51,.68,.04,0xF3EAD8,turnY=-16.0))
        /** The desktop app's seasonal and weather outfits (SeasonalAccessories.qml). */
        val HATS=mapOf(
            "witch_hat" to listOf(tube(152.0,1.10,.035,.85,DARK),cone(153.0,.67,.62,.63,DARK,10.0),tube(160.0,.61,.08,.59,GOLD)),
            "santa_hat" to listOf(cone(152.0,.72,.61,.65,RED,16.0),tube(151.0,.81,.09,.72,WHITE),ball(-14.0,209.0,0.0,.18,.18,.18,WHITE)),
            "party_hat" to listOf(cone(149.0,.57,.65,.57,GOLD),ball(0.0,212.0,0.0,.12,.12,.12,PINK))+(0..4).map {ball(sin(it*2.5)*(16-it*2),157.0+it*9,22.0-it*3,.06,.06,.03,PINK)},
            "bunny_ears" to listOf(-1,1).flatMap {listOf(ball(it*22.0,179.0,0.0,.22,.78,.15,WHITE,it*-12.0),ball(it*22.0,179.0,7.0,.12,.59,.035,PINK,it*-12.0))},
            "beanie" to listOf(ball(0.0,151.0,0.0,.82,.37,.72,KNIT),tube(144.0,.83,.08,.73,WHITE),ball(0.0,176.0,0.0,.17,.17,.17,WHITE)),
            "rain_hat" to listOf(ball(0.0,159.0,0.0,.78,.29,.72,RAIN),tube(149.0,1.04,.04,.90,RAIN),tube(154.0,.79,.045,.73,BAND)),
            "sun_hat" to listOf(ball(0.0,159.0,0.0,.70,.28,.64,STRAW),tube(149.0,1.15,.035,.94,STRAW),tube(156.0,.72,.05,.66,BAND)),
            "guard_cap" to listOf(ball(0.0,150.0,0.0,.74,.34,.68,0x2B3A67),tube(146.0,.76,.07,.70,0x1A2342),ball(0.0,146.0,34.0,.52,.05,.36,0x1A2342),ball(0.0,158.0,31.0,.11,.12,.05,GOLD)),
            "flower" to petals(5,PINK,GOLD),"poppy" to petals(5,RED,DARK),"shamrock" to petals(3,GREEN,GOLD),
            "heart" to listOf(ball(38.0,128.0,28.0,.14,.14,.05,RED),ball(48.0,128.0,28.0,.14,.14,.05,RED),Piece(Shape.BOX,43.0,122.0,28.0,.12,.12,.035,RED,45.0)),
            "bow_tie" to listOf(ball(-10.0,2.0,69.0,.22,.14,.06,GOLD,-25.0),ball(10.0,2.0,69.0,.22,.14,.06,GOLD,25.0),ball(0.0,2.0,72.0,.10,.10,.07,GOLD)))

        fun program(v:String,f:String):Int {
            fun shader(type:Int,source:String):Int {
                val s=glCreateShader(type);glShaderSource(s,source);glCompileShader(s)
                val ok=IntArray(1);glGetShaderiv(s,GL_COMPILE_STATUS,ok,0);check(ok[0]!=0) {glGetShaderInfoLog(s)};return s
            }
            val vs=shader(GL_VERTEX_SHADER,v);val fs=shader(GL_FRAGMENT_SHADER,f)
            val p=glCreateProgram();glAttachShader(p,vs);glAttachShader(p,fs);glLinkProgram(p)
            val ok=IntArray(1);glGetProgramiv(p,GL_LINK_STATUS,ok,0);check(ok[0]!=0) {glGetProgramInfoLog(p)}
            glDeleteShader(vs);glDeleteShader(fs);return p
        }

        // ── shaders ──
        private const val TO_SCREEN="""
            float sq(float x) { return x * x; }
            float cube(float x) { return x * x * x; }
            uniform mat4 uModel; uniform vec4 uPlace; uniform vec2 uView;
            vec4 screen(vec3 p) {
                vec4 w = uModel * vec4(p, 1.0);
                return vec4((uPlace.x + w.x * uPlace.z) / uView.x * 2.0 - 1.0, 1.0 - (uPlace.y - (w.y + 20.0) * uPlace.z) / uView.y * 2.0, -w.z / 600.0, 1.0);
            }"""
        private const val SHARP="""
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            float sq(float x) { return x * x; }
            float cube(float x) { return x * x * x; }
            uniform highp vec4 uPlace;
            const vec4 clothTint = vec4(.91, .87, .92, 1.0);
            const vec4 lidTint = clothTint;
            const vec4 lipTint = clothTint;
            vec4 seen(vec3 c, float a) { return vec4(pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)), clamp(a, 0.0, 1.0) * uPlace.w); }"""
        private const val GLASS_V="""
            attribute vec3 aPlace; attribute vec3 aFacing; attribute float aDown;
            uniform float clothTime, leftArm, rightArm, clothLagX, clothLagZ, flutterX, flutterZ, flutterLift, headTurn, headTilt, headPitch, restBlend;
            varying vec3 facing; varying vec3 sheetOriginal; varying float sheetDistance;"""+TO_SCREEN+"""
            vec3 rotateZ(vec3 p, float a) {
                return vec3(cos(a)*p.x-sin(a)*p.y,sin(a)*p.x+cos(a)*p.y,p.z);
            }
            vec3 headPose(vec3 p) {
                vec3 q=p-vec3(0.0,.55,0.0);
                float ax=radians(headPitch),ay=radians(headTurn);
                q=rotateZ(q,radians(headTilt));
                q=vec3(q.x,cos(ax)*q.y-sin(ax)*q.z,sin(ax)*q.y+cos(ax)*q.z);
                q=vec3(cos(ay)*q.x+sin(ay)*q.z,q.y,-sin(ay)*q.x+cos(ay)*q.z);
                return mix(p,q+vec3(0.0,.55,0.0),smoothstep(-.15,.15,p.y));
            }
            vec3 drape(vec3 p) {
                vec3 original=p;
                float fall=clamp((.55-original.y)/2.45,0.0,1.0);
                float lower=pow(fall*fall*(3.0-2.0*fall),1.25);
                float awake=1.0-restBlend*.65;
                float angle=atan(-original.z/.76,original.x);
                float phase=clothTime*1.5-lower*4.8;
                float side=smoothstep(.72,1.3,abs(p.x));
                float armBand=exp(-sq((p.y-.30)/.60));
                vec3 anchor=vec3(p.x<0.0?-.72:.72,.12,0.0);
                p=mix(p,rotateZ(p-anchor,p.x<0.0?leftArm:rightArm)+anchor,side*armBand);
                p.x+=lower*(clothLagX+awake*(.095*sin(phase)+.035*sin(clothTime*1.5+angle*3.0)));
                p.z+=lower*(clothLagZ-awake*.115*sin(phase+angle*2.0));
                p.y+=lower*awake*.14*sin(phase+angle*3.0);
                // A slow second wave keeps the sheet drifting gently (multiples of 1.5/24 keep the time wrap seamless).
                float drift=clothTime*.625-lower*2.6;
                p.x+=lower*awake*.030*sin(drift+angle*1.5);
                p.z+=lower*awake*.026*cos(drift*1.2+angle*2.0);
                float ripple=lower*lower*sin(angle*3.0-original.y*1.8);
                p.x+=lower*clamp(flutterX,-.045,.045)*(1.0+.25*ripple);
                p.z+=lower*clamp(flutterZ,-.04,.04)*(1.0-.25*ripple);
                p.y+=lower*clamp(flutterLift,-.025,.025)*(.7+.3*cos(angle*4.0));
                return headPose(p);
            }
            void main() {
                vec3 tangent = normalize(cross(aFacing, abs(aFacing.y) < .9 ? vec3(0, 1, 0) : vec3(1, 0, 0)));
                vec3 bitangent = cross(aFacing, tangent);
                vec3 moved = drape(aPlace);
                facing = mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * normalize(cross(drape(aPlace + tangent * .002) - moved, drape(aPlace + bitangent * .002) - moved));
                sheetOriginal = aPlace; sheetDistance = aDown;
                gl_Position = screen(moved);
            }"""
        private const val GLASS_F=SHARP+"""
            uniform highp float clothTime; uniform float starEnergy;
            varying vec3 facing; varying vec3 sheetOriginal; varying float sheetDistance;
            void main() {
                float sheetHeight = sheetOriginal.y;
                float fall=clamp((.55-sheetHeight)/2.45,0.0,1.0);
                float hem=smoothstep(.50,1.0,fall);
                float angle=atan(-sheetOriginal.z/.76,sheetOriginal.x);
                float edge=1.0-smoothstep(.982,1.0,sheetDistance);
                float grazing=cube(1.0-clamp(abs(dot(normalize(facing),normalize(vec3(0.0,0.0,1.0)))),0.0,1.0));
                vec3 pearlHue=mix(vec3(.76,.88,1.0),vec3(1.0,.82,.94),.5+.5*sin(angle*2.0+fall*2.0));
                float cheek=exp(-sq((abs(sheetOriginal.x)-.405)/.15)-sq((sheetOriginal.y-.49)/.085));
                cheek*=smoothstep(.35,.55,sheetOriginal.z);
                vec2 q=sheetOriginal.xy*vec2(1.5,1.1)+vec2(sheetOriginal.z*.6,0.0);
                float t=clothTime*.0625;
                float cloud=.5+.5*sin(q.x*2.3+2.1*sin(q.y*1.7+t*3.0)+t*2.0);
                cloud*=.5+.5*sin(q.y*2.9+1.7*sin(q.x*2.1-t*2.0)-t*4.0);
                vec3 night=mix(vec3(.004,.005,.024),vec3(.016,.011,.066),smoothstep(-1.6,1.2,sheetHeight));
                vec3 glow=mix(vec3(.018,.085,.36),vec3(.26,.035,.27),.5+.5*sin(angle+fall*3.0+t*2.0));
                vec3 veil=night+glow*cloud*.62+clothTint.rgb*grazing*vec3(.34,.40,.72)+vec3(.7,.08,.24)*cheek*.17;
                veil+=glow*starEnergy*.30;
                gl_FragColor = seen(veil, mix(.94,.80*edge,hem));
            }"""
        private const val FACE_V="""
            attribute vec3 aPlace; attribute vec3 aFacing; varying vec2 local; varying vec3 facing;"""+TO_SCREEN+"""
            void main() {
                local = aPlace.xy / 50.0;
                facing = mat3(uModel[0].xyz / dot(uModel[0].xyz, uModel[0].xyz), uModel[1].xyz / dot(uModel[1].xyz, uModel[1].xyz), uModel[2].xyz / dot(uModel[2].xyz, uModel[2].xyz)) * aFacing;
                gl_Position = screen(aPlace);
            }"""
        private const val EYE_F=SHARP+"""
            varying vec2 local;
            uniform float eyeBlink, eyeRest, eyeJoy, eyeCurious, eyeSkeptic, eyeSide, pupilX, pupilY;
            const float moodLaugh = 0.0, moodLove = 0.0, moodSleepy = 0.0, moodWink = 0.0;
            void main() {
                vec2 p = local;
                vec2 gaze = vec2(clamp(pupilX,-.28,.28), clamp(pupilY,-.20,.20));
                vec2 irisPoint = (p-gaze)/vec2(.68,.80);
                float radius = length(irisPoint);
                float iris = 1.0-smoothstep(.94,1.02,radius);
                float pupil = 1.0-smoothstep(.37,.43,radius);
                float angle = atan(irisPoint.y,irisPoint.x+.00001);
                float fibres = .5+.5*sin(angle*47.0+radius*12.0)*sin(angle*17.0-radius*8.0);
                vec3 irisColor = mix(vec3(.018,.12,.34),vec3(.05,.53,.94),smoothstep(.24,.72,radius));
                // Fade fine fibres at widget sizes so moving pupils do not sparkle.
                float detail=1.0-.35;
                irisColor *= .85+.15*mix(.5,fibres,detail);
                float collarette=exp(-sq((radius-.48)/.065));
                irisColor=mix(irisColor,vec3(.07,.61,.84),collarette*.27);
                irisColor = mix(irisColor,vec3(.025,.085,.13),smoothstep(.77,1.0,radius)*.85);
                vec3 sclera = mix(vec3(.98,.985,.99),vec3(.86,.89,.94),smoothstep(.55,1.25,length(p))*.35);
                float socket=smoothstep(.72,1.04,length(p*vec2(1.0,.93)));
                sclera=mix(sclera,lidTint.rgb*.91,socket*.45);
                vec3 color = mix(sclera,irisColor,iris);
                color = mix(color,vec3(.012,.021,.035),pupil*(1.0-moodLove));
                // Heart eyes: the iris becomes a glossy pink heart.
                color = mix(color,sclera,iris*moodLove);
                vec2 hp=(p-gaze)/vec2(.72,.70)*vec2(1.0,-1.0)+vec2(0.0,.06);
                float heartD=cube(hp.x*hp.x+hp.y*hp.y-.30)-hp.x*hp.x*cube(-hp.y)*.9;
                float heart=(1.0-smoothstep(-.0012,.0012,heartD))*step(-.95,hp.y);
                color=mix(color,mix(vec3(.93,.16,.36),vec3(1.0,.45,.62),smoothstep(.1,-.5,hp.y)),heart*moodLove);
                float glint = 1.0-smoothstep(.065,.13,length(p-gaze-vec2(-.14,.20)));
                float smallGlint = 1.0-smoothstep(.022,.055,length(p-gaze-vec2(.16,-.16)));
                color = mix(color,vec3(1.0),iris*max(glint,smallGlint*.65));
                float aperture = clamp(eyeBlink*(1.0-eyeRest*.85),.025,1.0);
                // Moods: sleepy lids droop; a wink closes the right eye; a laugh squeezes both into happy arcs.
                aperture = mix(aperture, aperture*.42, moodSleepy);
                if(eyeSide>0.0) aperture = mix(aperture, .03, moodWink);
                aperture = mix(aperture, .03, moodLaugh);
                float upper = -1.02 + 2.04*aperture - eyeCurious*.24*(eyeSide>0.0?1.0:.25);
                upper += moodLaugh*.42*(1.0-p.x*p.x) + (eyeSide>0.0?moodWink:0.0)*.30*(1.0-p.x*p.x);
                upper -= eyeSkeptic * (.82 + p.x * eyeSide * .16);
                float lower = -1.0 + eyeJoy*.50*(1.0-p.x*p.x);
                lower = mix(lower, upper+.004, max(moodLaugh, eyeSide>0.0?moodWink:0.0));
                float lid = max(smoothstep(upper-.045,upper+.045,p.y),
                                1.0-smoothstep(lower-.045,lower+.045,p.y));
                // A soft lid contact shadow and blue corneal bounce add depth without
                // changing the aperture mask or the playback-driven face controls.
                float lidShadow=exp(-sq((p.y-upper+.10)/.15))*(1.0-lid);
                color*=1.0-lidShadow*.16;
                float cornea=(1.0-smoothstep(.78,.98,radius))*smoothstep(.40,.82,radius);
                color+=vec3(.015,.040,.055)*cornea*iris;
                color = mix(color,lidTint.rgb*.96,lid);
                // A small lid crease keeps a fully closed eye readable.
                float crease = (1.0-smoothstep(.018,.045,abs(p.y-upper)))*(1.0-smoothstep(.65,.90,abs(p.x)));
                color = mix(color,vec3(.20,.18,.25),crease*(1.0-aperture)*.75);
                // Quieter, so the eyes sit softly in the glass.
                color=mix(color*vec3(.40,.44,.58),vec3(.014,.014,.062),lid);
                color=mix(color,irisColor*1.15,iris*(1.0-pupil)*(1.0-lid)*(1.0-moodLove)*.8);
                gl_FragColor = seen(color * 1.12, 1.0);
            }"""
        private const val MOUTH_F=SHARP+"""
            varying vec2 local;
            uniform float isSpeaking, mouthOpening, mouthWidth, expressionKind, formWidth, formHeight, formCurve, formOffset, formGrin, formKiss;
            void main() {
                vec2 p=local;
                float aa=0.025;
                float alpha=0.0;
                vec3 ink=vec3(0.055,0.045,0.075);
                vec3 interior=mix(ink,vec3(.19,.055,.10),1.0-smoothstep(-.60,.22,p.y));
                vec3 color=interior;
                float contour=0.0;
                float sealedLips=0.0;
                if(isSpeaking>0.5) {
                    // Playback supplies opening and SIGNED width. Narrow rounded vowels
                    // and wide shapes have distinct contours; no canned talking cycle.
                    float spread=clamp(mouthWidth,-1.0,1.0);
                    float w=clamp(.40+spread*.34,.12,.74);
                    float opening=clamp(mouthOpening,0.0,1.0);
                    float h=.014+opening*.67;
                    float curve=.10*(1.0-max(0.0,-spread))*p.x*p.x;
                    sealedLips=(1.0-smoothstep(.015,.045,opening))*(1.0-smoothstep(.018,.045,abs(p.y-curve)))*(1.0-smoothstep(.28,.36,abs(p.x)));
                    float sdf=length(vec2(p.x/w,(p.y-curve)/h))-1.0;
                    alpha=1.0-smoothstep(-aa,aa,sdf);
                    contour=1.0-smoothstep(.012,.065,abs(sdf));
                    float tongue=1.0-smoothstep(.85,1.08,length((p-vec2(0.0,-h*.55))/vec2(w*.64,max(.025,h*.28))));
                    vec3 tongueColor=mix(vec3(.65,.22,.33),vec3(.91,.43,.53),smoothstep(-h*.85,-h*.35,p.y));
                    color=mix(color,tongueColor,tongue*opening*.65);
                    // Spread vowels reveal a restrained upper tooth edge. The contour
                    // still comes directly from playback, including complete closures.
                    float teeth=smoothstep(.28,.60,spread)*smoothstep(.10,.22,opening)*(1.0-smoothstep(.48,.65,opening));
                    teeth*=smoothstep(.48,.68,(p.y-curve)/h);
                    color=mix(color,vec3(.96,.93,.91),teeth*.75);
                } else {
                float w=max(.12,formWidth), h=max(.03,formHeight);
                float xx=mix(p.x,abs(p.x)-.12,formKiss);
                float curve=formCurve*sq(p.x/w)+formOffset;
                float sdf=length(vec2(xx/w,(p.y-curve)/h))-1.0;
                alpha=1.0-smoothstep(-aa,aa,sdf);
                    contour=1.0-smoothstep(.012,.065,abs(sdf));
                float teeth=smoothstep(-.03,.015,p.y)*formGrin;
                color=mix(interior,vec3(.98,.95,.94),teeth);
                if(expressionKind<.5) {
                    float tongue=1.0-smoothstep(.90,1.08,length((p-vec2(0.0,-.40))/vec2(.23,.12)));
                    vec3 tongueColor=mix(vec3(.75,.24,.37),vec3(.96,.43,.55),smoothstep(-.53,-.35,p.y));
                    float crease=(1.0-smoothstep(.012,.035,abs(p.x)))*smoothstep(-.46,-.34,p.y);
                    color=mix(color,tongueColor*(1.0-crease*.12),tongue);
                }
                }
                color*=vec3(.62,.52,.72);
                color=mix(color,lipTint.rgb*.92,contour*.70);
                alpha=max(alpha,contour*.80);
                color=mix(color,ink,sealedLips);
                alpha=max(alpha,sealedLips*.9);
                gl_FragColor = vec4(color, clamp(alpha, 0.0, 1.0) * uPlace.w);
            }"""
        private const val BROW_F=SHARP+"""
            varying vec2 local;
            void main() {
                vec2 p=local;
                float arch=.26-.48*p.x*p.x;
                float taper=1.0-smoothstep(.62,.91,abs(p.x));
                float distance=p.y-arch;
                float ridge=(1.0-smoothstep(.12,.27,abs(distance)))*taper;
                float shadow=(1.0-smoothstep(.16,.40,abs(distance+.18)))*taper*.24;
                gl_FragColor = vec4(.86, .88, 1.0, ridge * .85 * uPlace.w);
            }"""
        private const val PLAIN_F=SHARP+"""
            varying vec3 facing; uniform vec3 colour; uniform vec3 rim; uniform float shine;
            void main() {
                float edge = 1.0 - clamp(abs(normalize(facing).z), 0.0, 1.0);
                gl_FragColor = seen(colour + rim * edge * edge * shine * .8, 1.0);
            }"""
    }
}
