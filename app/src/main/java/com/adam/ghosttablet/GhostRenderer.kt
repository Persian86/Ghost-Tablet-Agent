package com.adam.ghosttablet

import android.graphics.Color
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

internal data class GhostAppearance(val state: String="idle", val level: Float=0f,
    val accessory: String="none", val accent: Int=0xffb8a6ff.toInt(),
    val season: String="",val bank:Float=0f,val flightPitch:Float=0f,val flightYaw:Float=0f,
    val mouthOpen:Float=-1f,val mouthWide:Float=0f,
    val palette:String="classic",val wisp:Boolean=false,val translucent:Boolean=true,
    val glasses:Boolean=false,val bowTie:Boolean=false,val temperament:String="playful",
    val mood:String="")      // laugh | love | sleepy | wink | "" (see GhostMood)

/** GLES 2 renderer: real meshes, depth, lit normals and a deforming cloth sheet. */
internal class GhostRenderer(private val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var appearance = GhostAppearance()
    private data class GpuMesh(val buffer: java.nio.FloatBuffer, val indices: java.nio.ShortBuffer, val count: Int)
    private val meshes=HashMap<String,GpuMesh>()
    private var motion=GhostMotion()
    private val pendingAction=java.util.concurrent.atomic.AtomicReference<String?>(null)
    fun cancelQueuedSwoop(){pendingAction.set(null)}
    fun requestSwoop()=requestAction("swoop")
    fun requestGreeting()=requestAction("wave")
    fun requestGesture(name:String)=requestAction(name)
    private fun requestAction(name:String):Boolean {
        if(!GhostGestures.supports(name))return false
        if(!isReady || performing || appearance.state !in setOf("idle","ready") || appearance.season=="anzac")return false
        return pendingAction.compareAndSet(null,name)
    }
    @Volatile var performing=false; private set
    private var epoch=SystemClock.elapsedRealtime()
    @Volatile private var program=0
    val isReady: Boolean get() = program != 0
    private val uniforms=HashMap<String,Int>()
    private var pos=0; private var normal=0
    private val projection=FloatArray(16); private val camera=FloatArray(16)
    private val vp=FloatArray(16); private val parent=FloatArray(16)
    private val model=FloatArray(16); private val mvp=FloatArray(16)
    private val inverse=FloatArray(16); private val normals=FloatArray(9)
    private var aspect=1f
    private val white=Color.rgb(248,246,242); private val black=Color.rgb(9,9,15)
    private val pink=Color.rgb(243,169,188); private val red=Color.rgb(214,53,78)
    private val dark=Color.rgb(36,27,53); private val green=Color.rgb(54,172,112)
    private val navy=Color.rgb(22,34,74); private val gold=Color.rgb(230,184,80)
    private var time=0f; private var wave=0f
    private var presence=1f
    // Eased weights for the four moods (laugh, love, sleepy, wink) so faces change softly.
    private val moodW=FloatArray(4)
    private var moodAt=0f
    /** Night-sky glass with slow clouds of colour inside, like the desktop Ghost. */
    private var galaxy=false
    private var energy=0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            // A recreated surface must prove a visible frame before hiding fallback.
            pendingAction.set(null);motion.resetTransient();performing=false;presence=1f
            fun shader(type: Int, source: String): Int {
                val s=glCreateShader(type); glShaderSource(s,source); glCompileShader(s)
                val ok=IntArray(1); glGetShaderiv(s,GL_COMPILE_STATUS,ok,0)
                check(ok[0]!=0) { glGetShaderInfoLog(s) }; return s
            }
            val v=shader(GL_VERTEX_SHADER,VERTEX); val f=shader(GL_FRAGMENT_SHADER,FRAGMENT)
            program=glCreateProgram(); glAttachShader(program,v); glAttachShader(program,f); glLinkProgram(program)
            val ok=IntArray(1); glGetProgramiv(program,GL_LINK_STATUS,ok,0)
            check(ok[0]!=0) { glGetProgramInfoLog(program) }
            glDeleteShader(v); glDeleteShader(f)
            uniforms.clear()
            listOf("uMvp","uModel","uNormal","uColor","uAccent","uTime","uCloth","uWave","uGloss","uHead","uArms","uDrapeGesture","uLag","uFlutter","uPresence","uTransparency","uGlow","uMouth","uMouthShape","uEye","uEyeSkeptic","uEyeShape","uEyeGaze","uEyeSide","uLidTint","uMouthForm","uMouthDetail","uRest","uMood","uGalaxy","uCloud","uEnergy").forEach {
                uniforms[it]=glGetUniformLocation(program,it)
            }
            pos=glGetAttribLocation(program,"aPosition"); normal=glGetAttribLocation(program,"aNormal")
            meshes.clear()
            mapOf("cloth" to GhostMesh.cloth(), "sphere" to GhostMesh.sphere(), "cone" to GhostMesh.cone(), "mouth" to GhostMesh.mouth()).forEach { (name,m) ->
                val b=ByteBuffer.allocateDirect(m.vertices.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(m.vertices); position(0) }
                val i=ByteBuffer.allocateDirect(m.indices.size*2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(m.indices); position(0) }
                meshes[name]=GpuMesh(b,i,m.indices.size)
            }
            glEnable(GL_DEPTH_TEST); glEnable(GL_BLEND); glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA)
            glClearColor(0f,0f,0f,0f)
            Matrix.setLookAtM(camera,0,0f,0f,7f,0f,0f,0f,0f,1f,0f)
        } catch(e: Exception) {
            android.util.Log.e("Ghost3D","Renderer unavailable; using canvas fallback",e)
            program=0; failed()
        }
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        glViewport(0,0,width,height); aspect=width.toFloat()/height.coerceAtLeast(1)
    }
    override fun onDrawFrame(gl: GL10?) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if(program==0) return
        val a=appearance
        var elapsed=SystemClock.elapsedRealtime()-epoch
        // Float seconds lose precision after many hours awake (a wall hub never restarts): motion
        // steps instead of gliding and the cloth's normals turn crumpled. Restart the clock while
        // Ghost rests, or after two days at the next quiet idle moment.
        val resting=a.state in setOf("sleeping","asleep","muted")
        if(motion.trick.isEmpty() && pendingAction.get()==null &&
            ((resting && elapsed>REBASE_MS) || (a.state in setOf("idle","ready") && elapsed>FORCE_REBASE_MS))) {
            epoch=SystemClock.elapsedRealtime();motion=GhostMotion();elapsed=0L
        }
        time=elapsed/1000f
        val tall=a.wisp || a.accessory in setOf("witch_hat","santa_hat","party_hat","bunny_ears","beanie",
            "guard_cap")
        val half=if(tall) 2.90f else 2.50f
        val hh=max(half,(if(tall)2.50f else 2.25f)/aspect); val hw=hh*aspect
        Matrix.orthoM(projection,0,-hw,hw,-hh-.20f,hh-.20f,1f,12f); Matrix.multiplyMM(vp,0,projection,0,camera,0)
        pendingAction.getAndSet(null)?.let { motion.startTrick(it,time,a.state,a.season) }
        val p=motion.frame(time,a.state,a.season,-a.bank/18f,a.flightPitch/9f,a.temperament,a.level); wave=p.wave;presence=p.presence
        performing=motion.trick.isNotEmpty()
        Matrix.setIdentityM(parent,0); Matrix.translateM(parent,0,p.x,p.y,0f)
        Matrix.rotateM(parent,0,p.roll+a.bank,0f,0f,1f); Matrix.rotateM(parent,0,p.yaw+a.flightYaw,0f,1f,0f); Matrix.rotateM(parent,0,p.pitch+a.flightPitch,1f,0f,0f)
        Matrix.scaleM(parent,0,(1+p.squash*.05f-p.stretch*.55f)*p.fit,(1+sin(time*1.35f)*.009f-p.squash*.07f+p.stretch)*p.fit,p.fit)
        glUseProgram(program)
        glUniform3f(u("uHead"),p.soft.pitch*PI.toFloat()/180,(p.soft.turn+p.attentionHead-p.notice*8)*PI.toFloat()/180,p.soft.tilt*PI.toFloat()/180)
        val listeningArms=p.listening*.08f
        val thinkingArm=if(motion.trick=="think")p.face.curious*.24f else 0f
        glUniform2f(u("uArms"),p.soft.left-p.face.joy*.35f-p.face.surprise*.16f-listeningArms+p.face.rest*.35f,
            p.soft.right+p.face.joy*.35f+thinkingArm+p.face.surprise*.16f+listeningArms-p.face.rest*.35f)
        glUniform3f(u("uDrapeGesture"),p.cover,p.clap,p.point)
        glUniform2f(u("uLag"),p.soft.lagX,p.soft.lagZ)
        glUniform3f(u("uFlutter"),p.soft.flutterX,p.soft.flutterZ,p.soft.flutterLift)
        glUniform1f(u("uPresence"),presence)
        glUniform1f(u("uTransparency"),if(a.translucent)1f else 0f)
        glUniform1f(u("uGlow"),if(a.palette=="glow") .38f else .06f)
        glUniform1f(u("uRest"),p.face.rest)
        val sheet=when(a.palette){"pink"->Color.rgb(255,210,230);"mint"->Color.rgb(201,246,229);"glow"->Color.rgb(187,255,225);else->white}
        galaxy=a.palette=="galaxy"
        energy+=((if(a.state=="speaking")(if(a.mouthOpen>=0f)a.mouthOpen else a.level).coerceIn(0f,1f) else if(a.state=="listening").25f else 0f)-energy)*.12f
        glUniform1f(u("uGalaxy"),if(galaxy)1f else 0f);glUniform1f(u("uEnergy"),energy)
        glUniform1f(u("uCloud"),((elapsed/1000.0)%SHADER_PERIOD*.0625).toFloat())

        // The shader only uses uTime*1.5, so wrap it on a whole number of those cycles: same motion, full precision.
        glUniform1f(u("uTime"),((elapsed/1000.0)%SHADER_PERIOD).toFloat()); glUniform1f(u("uWave"),wave)
        glUniform3f(u("uAccent"),Color.red(a.accent)/255f,Color.green(a.accent)/255f,Color.blue(a.accent)/255f)
        glEnable(GL_CULL_FACE);glCullFace(GL_BACK) // Avoid unsorted translucent reverse faces.
        part("cloth",0f,0f,0f,1f,1f,1f,sheet,cloth=true)
        glDisable(GL_CULL_FACE)
        Matrix.translateM(parent,0,0f,.55f,0f)
        Matrix.rotateM(parent,0,p.soft.turn+p.attentionHead-p.notice*8,0f,1f,0f)
        Matrix.rotateM(parent,0,p.soft.pitch,1f,0f,0f)
        Matrix.rotateM(parent,0,p.soft.tilt,0f,0f,1f)
        Matrix.translateM(parent,0,0f,-.55f,0f)
        val dtMood=(time-moodAt).coerceIn(0f,.1f);moodAt=time
        val want=when(a.mood){"laugh"->0;"love"->1;"sleepy"->2;"wink"->3;else->-1}
        for(i in 0..3) moodW[i]+=((if(i==want)1f else 0f)-moodW[i])*(1f-kotlin.math.exp(-dtMood*(if(i==3)14f else 6f)))
        glUniform4f(u("uMood"),moodW[0],moodW[1],moodW[2],moodW[3])
        glUniform1f(u("uEyeSkeptic"),p.notice)
        glUniform4f(u("uEyeShape"),p.blink,p.face.rest,p.face.joy,p.face.curious)
        glUniform2f(u("uEyeGaze"),(p.gazeX*2.6f+p.attentionGaze*.01f)/.15f,p.gazeY*2.6f/.19f)
        glUniform3f(u("uLidTint"),Color.red(sheet)/255f,Color.green(sheet)/255f,Color.blue(sheet)/255f)
        for(s in listOf(-1,1)) {
            glUniform1f(u("uEyeSide"),s.toFloat())
            part("sphere",s*.305f,.83f+p.face.surprise*.015f,.57f,.245f,.22f,.035f,if(galaxy)Color.rgb(196,194,208) else sheet)
            part("sphere",s*.305f,.83f+p.face.surprise*.015f,.59f,.233f,.20f*(1+p.face.surprise*.14f),.06f,
                Color.WHITE,rotation=-s*(4+p.face.worried*5),gloss=1f,eye=true)
            val brow=if(galaxy)Color.rgb(226,230,255) else Color.rgb((Color.red(sheet)*.75f+89*.25f).toInt(),(Color.green(sheet)*.75f+91*.25f).toInt(),(Color.blue(sheet)*.75f+112*.25f).toInt())
            part("sphere",s*.305f-s*p.face.worried*.012f,1.11f+p.face.surprise*.04f+p.face.curious*(if(s<0).03f else -.01f),.49f,
                .14f,.0135f,.016f,brow,rotation=s*(p.face.worried*18-p.face.curious*12))
            // Soft blush is shaded directly into the cloth.
        }
        val mf=p.face.mouth.copyOf()
        // A laugh opens a wide, smiling mouth (with a bob); sleepy is a small soft "o".
        val laugh=moodW[0]*(1f-p.face.rest);val sleepy=moodW[2]*(1f-moodW[0])
        val bob=.5f+.5f*sin(time*14f)
        mf[0]+=(.50f-mf[0])*laugh; mf[1]+=(.30f+.10f*bob-mf[1])*laugh; mf[2]+=(.30f-mf[2])*laugh; mf[4]+=(.65f-mf[4])*laugh
        mf[0]+=(.16f-mf[0])*sleepy*.6f; mf[1]+=(.10f-mf[1])*sleepy*.6f
        glUniform4f(u("uMouthForm"),mf[0],mf[1],mf[2],mf[3])
        glUniform2f(u("uMouthDetail"),mf[4],mf[5])
        val speaking=a.state=="speaking"
        glUniform4f(u("uMouthShape"),(if(a.mouthOpen>=0f)a.mouthOpen else a.level).coerceIn(0f,1f),a.mouthWide.coerceIn(-1f,1f),p.expression.toFloat(),if(speaking)1f else 0f)
        part("mouth",0f,.29f,.69f,.38f,.23f,1f,black)
        dark(galaxy)
        if(a.wisp) for(i in 0..9) {
            part("sphere",(i/9f).pow(2)*.08f-p.soft.lagX*i*.07f,1.45f+i*.023f,p.soft.lagZ*i*.06f,
                .06f-i*.005f,.05f-i*.004f,.045f-i*.0035f,sheet)
        }
        dark(galaxy)
        accessories(a.accessory,a.accent)
        if(a.glasses && a.accessory!="sunglasses") accessories("sunglasses",a.accent)
        if(a.bowTie && a.accessory!="bow_tie") accessories("bow_tie",a.accent)
        dark(false)
        // Existing SeasonParticles remains responsible for holiday effects.
    }
    /** What he wears is darkened to suit the glass. */
    private var dimmed=false
    private fun dark(on:Boolean){dimmed=on}
    private fun dim(c:Int)=if(!dimmed)c else Color.rgb((Color.red(c)*.30f+5).toInt(),(Color.green(c)*.30f+5).toInt(),(Color.blue(c)*.32f+13).toInt())
    private fun u(name: String)=uniforms.getValue(name)
    private fun part(mesh: String,x: Float,y: Float,z: Float,sx: Float,sy: Float,sz: Float,color: Int,
                     rotation: Float=0f,gloss: Float=0f,cloth: Boolean=false,eye:Boolean=false) {
        val m=meshes.getValue(mesh)
        System.arraycopy(parent,0,model,0,16); Matrix.translateM(model,0,x,y,z)
        if(rotation!=0f) Matrix.rotateM(model,0,rotation,0f,0f,1f)
        Matrix.scaleM(model,0,sx,sy,sz); Matrix.multiplyMM(mvp,0,vp,0,model,0)
        Matrix.invertM(inverse,0,model,0)
        for(r in 0..2) for(c in 0..2) normals[c*3+r]=inverse[r*4+c]
        glUniformMatrix4fv(u("uMvp"),1,false,mvp,0); glUniformMatrix4fv(u("uModel"),1,false,model,0)
        glUniformMatrix3fv(u("uNormal"),1,false,normals,0)
        glUniform4f(u("uColor"),Color.red(dim(color))/255f,Color.green(dim(color))/255f,Color.blue(dim(color))/255f,1f)
        glUniform1f(u("uEye"),if(eye)1f else 0f)
        glUniform1f(u("uMouth"),if(mesh=="mouth")1f else 0f)
        glUniform1f(u("uCloth"),if(cloth) 1f else 0f); glUniform1f(u("uGloss"),if(dimmed)0f else gloss)
        m.buffer.position(0); glVertexAttribPointer(pos,3,GL_FLOAT,false,24,m.buffer); glEnableVertexAttribArray(pos)
        m.buffer.position(3); glVertexAttribPointer(normal,3,GL_FLOAT,false,24,m.buffer); glEnableVertexAttribArray(normal)
        m.indices.position(0); glDrawElements(GL_TRIANGLES,m.count,GL_UNSIGNED_SHORT,m.indices)
    }
    private val accessoryParent=FloatArray(16)
    private fun accessories(kind: String, accent: Int) {
        System.arraycopy(parent,0,accessoryParent,0,16)
        // Hats sit down on the crown of the head. At .39 the brims floated above it like
        // a halo (seen on the bedroom hub); .28 rests them on the dome.
        if(kind!="sunglasses" && kind!="bow_tie")Matrix.translateM(parent,0,0f,.28f,0f)
        fun ball(x:Float,y:Float,z:Float,sx:Float,sy:Float,sz:Float,c:Int,gloss:Float=0f)=part("sphere",x,y,z,sx,sy,sz,c,gloss=gloss)
        when(kind) {
            "witch_hat" -> { ball(0f,1.13f,0f,.55f,.025f,.43f,dark); part("cone",0f,1.14f,0f,.34f,.62f,.32f,dark,10f); ball(0f,1.21f,.01f,.31f,.04f,.30f,accent) }
            "santa_hat" -> { part("cone",0f,1.13f,0f,.36f,.61f,.33f,red,16f); ball(0f,1.12f,0f,.41f,.055f,.36f,Color.WHITE); ball(-.17f,1.72f,0f,.09f,.09f,.09f,Color.WHITE) }
            "party_hat" -> { part("cone",0f,1.10f,0f,.29f,.65f,.29f,accent); ball(0f,1.76f,0f,.065f,.065f,.065f,pink) }
            "bunny_ears" -> for(s in listOf(-1,1)) { ball(s*.22f,1.40f,0f,.11f,.39f,.08f,Color.WHITE); ball(s*.22f,1.40f,.075f,.06f,.30f,.02f,pink) }
            "beanie" -> { ball(0f,1.12f,0f,.41f,.19f,.36f,accent); ball(0f,1.05f,0f,.42f,.04f,.37f,Color.WHITE); ball(0f,1.37f,0f,.085f,.085f,.085f,Color.WHITE) }
            "guard_cap" -> {                                   // Security Guard: peaked cap, chequered band, badge
                ball(0f,1.17f,-.03f,.45f,.15f,.41f,navy)
                ball(0f,1.07f,0f,.415f,.06f,.375f,Color.WHITE)
                for(i in -4..4) if(i%2==0) { val t=i*.28f; ball(sin(t)*.405f,1.07f,cos(t)*.37f,.05f,.055f,.02f,navy) }
                ball(0f,1.03f,.34f,.31f,.022f,.17f,black)                               // visor
                ball(0f,1.19f,.375f,.065f,.075f,.02f,gold); ball(0f,1.19f,.39f,.03f,.035f,.012f,Color.WHITE)  // badge
            }
            "sunglasses" -> { for(s in listOf(-1,1)) ball(s*.305f,.83f,.67f,.25f,.20f,.03f,dark); ball(0f,.83f,.69f,.31f,.015f,.02f,dark) }
            "bow_tie" -> { ball(-.1f, .02f,.69f,.12f,.075f,.03f,accent); ball(.1f, .02f,.69f,.12f,.075f,.03f,accent); ball(0f, .02f,.72f,.05f,.05f,.035f,accent) }
            "heart" -> {
                ball(.38f,.89f,.28f,.065f,.065f,.025f,red); ball(.48f,.89f,.28f,.065f,.065f,.025f,red)
                part("cone",.43f,.88f,.28f,.09f,.13f,.025f,red,180f)
            }
            "flower","poppy","shamrock" -> {
                val n=if(kind=="shamrock") 3 else 5
                for(i in 0 until n) { val t=i*2*PI.toFloat()/n; ball(.43f+cos(t)*.08f,.85f+sin(t)*.08f,.28f,.08f,.08f,.025f,if(kind=="shamrock") green else if(kind=="flower") pink else red) }
                ball(.43f,.85f,.31f,.04f,.04f,.025f,if(kind=="poppy") dark else accent)
            }
        }
        System.arraycopy(accessoryParent,0,parent,0,16)
    }
    companion object {
        private const val REBASE_MS=6*60*60*1000L
        private const val FORCE_REBASE_MS=48*60*60*1000L
        private val SHADER_PERIOD=24*2*PI/1.5
        private val VERTEX="""
            attribute vec3 aPosition; attribute vec3 aNormal;
            uniform mat4 uMvp; uniform mat4 uModel; uniform mat3 uNormal;
            uniform float uTime; uniform mediump float uCloth; uniform float uWave;
            uniform vec3 uHead;uniform vec2 uArms;uniform vec3 uDrapeGesture;uniform vec2 uLag;uniform vec3 uFlutter;uniform float uRest;
            varying mediump vec3 vNormal; varying mediump vec3 vPosition;varying mediump vec3 vLocal;
vec3 rotateZ(vec3 p, float a) {
    return vec3(cos(a)*p.x-sin(a)*p.y,sin(a)*p.x+cos(a)*p.y,p.z);
}
vec3 headPose(vec3 p) {
    vec3 q=p-vec3(0.0,.55,0.0);
    float ax=uHead.x,ay=uHead.y;
    q=rotateZ(q,uHead.z);
    q=vec3(q.x,cos(ax)*q.y-sin(ax)*q.z,sin(ax)*q.y+cos(ax)*q.z);
    q=vec3(cos(ay)*q.x+sin(ay)*q.z,q.y,-sin(ay)*q.x+cos(ay)*q.z);
    return mix(p,q+vec3(0.0,.55,0.0),smoothstep(-.15,.15,p.y));
}
vec3 drape(vec3 p) {
    vec3 original=p;
    float fall=clamp((.55-original.y)/2.45,0.0,1.0);
    float lower=pow(fall*fall*(3.0-2.0*fall),1.25);
    float awake=1.0-uRest*.65;
    float angle=atan(-original.z/.76,original.x);
    float phase=uTime*1.5-lower*4.8;
    float side=smoothstep(.72,1.3,abs(p.x));
    float armBand=exp(-pow((p.y-.30)/.60,2.0));
    vec3 anchor=vec3(p.x<0.0?-.72:.72,.12,0.0);
    p=mix(p,rotateZ(p-anchor,p.x<0.0?uArms.x:uArms.y)+anchor,side*armBand);
    float tip=side*armBand;
    p.x-=sign(original.x)*tip*(uDrapeGesture.x*.75+uDrapeGesture.y*.80);
    p.y+=tip*uDrapeGesture.x*.18;
    p.z+=tip*(uDrapeGesture.x*.60+uDrapeGesture.y*.45);
    p.x+=max(0.0,sign(original.x))*tip*uDrapeGesture.z*.20;
    p.x+=lower*(uLag.x+awake*(.095*sin(phase)+.035*sin(uTime*1.5+angle*3.0)));
    p.z+=lower*(uLag.y-awake*.115*sin(phase+angle*2.0));
    p.y+=lower*awake*.14*sin(phase+angle*3.0);
    float drift=uTime*.625-lower*2.6;
    p.x+=lower*awake*.030*sin(drift+angle*1.5);
    p.z+=lower*awake*.026*cos(drift*1.2+angle*2.0);
    float ripple=lower*lower*sin(angle*3.0-original.y*1.8);
    p.x+=lower*clamp(uFlutter.x,-.045,.045)*(1.0+.25*ripple);
    p.z+=lower*clamp(uFlutter.y,-.04,.04)*(1.0-.25*ripple);
    p.y+=lower*clamp(uFlutter.z,-.025,.025)*(.7+.3*cos(angle*4.0));
    return headPose(p);
}
            void main() {
                vec3 p=aPosition;vec3 n=aNormal;
                if(uCloth>.5){vec3 t=normalize(cross(n,abs(n.y)<.9?vec3(0,1,0):vec3(1,0,0)));vec3 b=cross(n,t);p=drape(aPosition);n=normalize(cross(drape(aPosition+t*.002)-p,drape(aPosition+b*.002)-p));}
                vNormal=normalize(uNormal*n);vPosition=(uModel*vec4(p,1)).xyz;vLocal=aPosition;
                gl_Position=uMvp*vec4(p,1);
            }
        """.trimIndent()
        private val FRAGMENT="""
            precision mediump float;
            uniform vec4 uMouthForm;uniform vec2 uMouthDetail;
            uniform float uEyeSkeptic;uniform float uEye;uniform vec4 uEyeShape;uniform vec2 uEyeGaze;uniform float uEyeSide;uniform vec3 uLidTint;
            uniform vec4 uMood;
            uniform vec4 uColor;uniform vec3 uAccent;uniform float uCloth;uniform float uGloss;
            uniform float uGalaxy;uniform float uCloud;uniform float uEnergy;
            vec4 seen(vec3 c,float a){return vec4(pow(max(c,vec3(0.0)),vec3(1.0/2.2)),a);}
            uniform float uPresence;uniform float uTransparency;uniform float uGlow;uniform float uMouth;uniform vec4 uMouthShape;
            varying vec3 vNormal;varying vec3 vPosition;varying vec3 vLocal;
            void main() {
                if(uMouth>.5) {
    vec2 p=vLocal.xy;
    float aa=0.025;
    float alpha=0.0;
    vec3 ink=vec3(0.055,0.045,0.075);
    vec3 interior=mix(ink,vec3(.19,.055,.10),1.0-smoothstep(-.60,.22,p.y));
    vec3 color=interior;
    float contour=0.0;
    if(uMouthShape.w>0.5) {
        // Playback supplies opening and SIGNED width. Narrow rounded vowels
        // and wide shapes have distinct contours; no canned talking cycle.
        float w=0.44+clamp(uMouthShape.y,-1.0,1.0)*0.16;
        float h=0.035+clamp(uMouthShape.x,0.0,1.0)*0.62;
        float curve=0.10*p.x*p.x;
        float sdf=length(vec2(p.x/w,(p.y-curve)/h))-1.0;
        alpha=1.0-smoothstep(-aa,aa,sdf);
        contour=1.0-smoothstep(.012,.065,abs(sdf));
        float tongue=1.0-smoothstep(.85,1.08,length((p-vec2(0.0,-h*.55))/vec2(w*.64,max(.025,h*.28))));
        color=mix(color,vec3(.72,.33,.43),tongue*uMouthShape.x*.65);
    } else {
    float w=max(.12,uMouthForm.x), h=max(.03,uMouthForm.y);
    float xx=mix(p.x,abs(p.x)-.12,uMouthDetail.y);
    float curve=uMouthForm.z*pow(p.x/w,2.0)+uMouthForm.w;
    float sdf=length(vec2(xx/w,(p.y-curve)/h))-1.0;
    alpha=1.0-smoothstep(-aa,aa,sdf);
        contour=1.0-smoothstep(.012,.065,abs(sdf));
    float teeth=smoothstep(-.03,.015,p.y)*uMouthDetail.x;
    color=mix(interior,vec3(.98,.95,.94),teeth);
    if(uMouthShape.z<.5) {
        float tongue=1.0-smoothstep(.90,1.08,length((p-vec2(0.0,-.40))/vec2(.23,.12)));
        color=mix(color,vec3(.88,.32,.46),tongue);
    }
    }
    if(uGalaxy>.5)color*=vec3(.62,.52,.72);
    color=mix(color,uLidTint*.92,contour*.70);
    alpha=max(alpha,contour*.80);
gl_FragColor=vec4(color,alpha*uPresence);return;
                }
                vec3 surfaceColor=uColor.rgb;float gloss=uGloss;
                if(uEye>.5) {
    vec2 p = vLocal.xy;
    vec2 gaze = vec2(clamp(uEyeGaze.x,-.28,.28), clamp(uEyeGaze.y,-.20,.20));
    vec2 irisPoint = (p-gaze)/vec2(.68,.80);
    float radius = length(irisPoint);
    float iris = 1.0-smoothstep(.94,1.02,radius);
    float pupil = 1.0-smoothstep(.37,.43,radius);
    float angle = atan(irisPoint.y,irisPoint.x+.00001);
    float fibres = .5+.5*sin(angle*47.0+radius*12.0)*sin(angle*17.0-radius*8.0);
    vec3 irisColor = mix(vec3(.018,.12,.34),vec3(.05,.53,.94),smoothstep(.24,.72,radius));
    irisColor *= .85+.15*fibres;
    float collarette=exp(-pow((radius-.48)/.065,2.0));
    irisColor=mix(irisColor,vec3(.07,.61,.84),collarette*.27);
    irisColor = mix(irisColor,vec3(.025,.085,.13),smoothstep(.77,1.0,radius)*.85);
    vec3 sclera = mix(vec3(.98,.985,.99),vec3(.86,.89,.94),smoothstep(.55,1.25,length(p))*.35);
    vec3 color = mix(sclera,irisColor,iris);
    color = mix(color,vec3(.012,.021,.035),pupil*(1.0-uMood.y));
    // Heart eyes: the iris becomes a glossy pink heart.
    color=mix(color,sclera,iris*uMood.y);
    vec2 hp=(p-gaze)/vec2(.72,.70)*vec2(1.0,-1.0)+vec2(0.0,.06);
    float heartD=pow(hp.x*hp.x+hp.y*hp.y-.30,3.0)-hp.x*hp.x*pow(-hp.y,3.0)*.9;
    float heart=(1.0-smoothstep(-.0012,.0012,heartD))*step(-.95,hp.y);
    color=mix(color,mix(vec3(.93,.16,.36),vec3(1.0,.45,.62),smoothstep(.1,-.5,hp.y)),heart*uMood.y);
    float glint = 1.0-smoothstep(.065,.13,length(p-gaze-vec2(-.14,.20)));
    float smallGlint = 1.0-smoothstep(.022,.055,length(p-gaze-vec2(.16,-.16)));
    color = mix(color,vec3(1.0),iris*max(glint,smallGlint*.65));
    float aperture = clamp(uEyeShape.x*(1.0-uEyeShape.y*.85),.025,1.0);
    // Moods: sleepy lids droop; a wink closes the right eye; a laugh squeezes both into happy arcs.
    aperture = mix(aperture, aperture*.42, uMood.z);
    if(uEyeSide>0.0) aperture = mix(aperture, .03, uMood.w);
    aperture = mix(aperture, .03, uMood.x);
    float upper = -1.02 + 2.04*aperture - uEyeShape.w*.24*(uEyeSide>0.0?1.0:.25);
    upper += uMood.x*.42*(1.0-p.x*p.x) + (uEyeSide>0.0?uMood.w:0.0)*.30*(1.0-p.x*p.x);
    upper -= uEyeSkeptic * (.82 + p.x * uEyeSide * .16);
    float lower = -1.0 + uEyeShape.z*.50*(1.0-p.x*p.x);
    // Laughing / winking eyes close right up into a curved crease (^).
    lower = mix(lower, upper+.004, max(uMood.x, uEyeSide>0.0?uMood.w:0.0));
    float lid = max(smoothstep(upper-.045,upper+.045,p.y),
                    1.0-smoothstep(lower-.045,lower+.045,p.y));
    // A soft lid contact shadow and blue corneal bounce add depth without
    // changing the aperture mask or the playback-driven face controls.
    float lidShadow=exp(-pow((p.y-upper+.10)/.15,2.0))*(1.0-lid);
    color*=1.0-lidShadow*.16;
    float cornea=(1.0-smoothstep(.78,.98,radius))*smoothstep(.40,.82,radius);
    color+=vec3(.015,.040,.055)*cornea*iris;
    color = mix(color,uLidTint*.96,lid);
    // A small lid crease keeps a fully closed eye readable.
    float crease = (1.0-smoothstep(.018,.045,abs(p.y-upper)))*(1.0-smoothstep(.65,.90,abs(p.x)));
    color = mix(color,vec3(.20,.18,.25),crease*(1.0-aperture)*.75);
                    if(uGalaxy>.5) {
                        // Quieter, so the eyes sit softly in the glass.
                        color=mix(color*vec3(.40,.44,.58),vec3(.014,.014,.062),lid);
                        color=mix(color,irisColor*1.15,iris*(1.0-pupil)*(1.0-lid)*(1.0-uMood.y)*.8);
                        color=mix(color,vec3(.30,.32,.55),crease*(1.0-aperture)*.8);
                        gl_FragColor=seen(color*1.12,uPresence);return;
                    }
                    surfaceColor=color;gloss=mix(.82,.02,lid);
                }
                vec3 n=normalize(vNormal);if(!gl_FrontFacing)n=-n;
                if(uCloth>.5 && uGalaxy>.5) {
                    // The desktop Ghost's galaxy glass (cloth.frag there).
                    float down=clamp((.55-vLocal.y)/2.45,0.0,1.0);float low=smoothstep(.50,1.0,down);float round=atan(-vLocal.z/.76,vLocal.x);
                    float hemAt=-1.76+.13*cos(7.0*round+.65)+.035*cos(3.0*round);float soft=smoothstep(-.008,.055,vLocal.y-hemAt);
                    float glancing=1.0-clamp(abs(n.z),0.0,1.0);glancing=glancing*glancing*glancing;
                    float cx=(abs(vLocal.x)-.405)/.15;float cy=(vLocal.y-.49)/.085;float rosy=exp(-cx*cx-cy*cy)*smoothstep(.35,.55,vLocal.z);
                    vec2 q=vLocal.xy*vec2(1.5,1.1)+vec2(vLocal.z*.6,0.0);
                    float cloud=.5+.5*sin(q.x*2.3+2.1*sin(q.y*1.7+uCloud*3.0)+uCloud*2.0);
                    cloud*=.5+.5*sin(q.y*2.9+1.7*sin(q.x*2.1-uCloud*2.0)-uCloud*4.0);
                    vec3 night=mix(vec3(.004,.005,.024),vec3(.016,.011,.066),smoothstep(-1.6,1.2,vLocal.y));
                    vec3 glow=mix(vec3(.018,.085,.36),vec3(.26,.035,.27),.5+.5*sin(round+down*3.0+uCloud*2.0));
                    vec3 veil=night+glow*(cloud*.62+uEnergy*.30)+vec3(.31,.35,.66)*glancing+vec3(.7,.08,.24)*rosy*.17;
                    gl_FragColor=seen(veil,mix(.94,mix(1.0,.80,uTransparency)*soft,low)*uPresence);return;
                }
                vec3 light=normalize(vec3(-.5,.8,1));float diffuse=max((dot(n,light)+.28)/1.28,0.0);
                float fill=max(dot(n,normalize(vec3(.7,.2,-.8))),0.0);
                vec3 base=mix(surfaceColor,mix(surfaceColor,uAccent,.07),uCloth);
                float rim=pow(1.0-max(dot(n,normalize(vec3(0,0,7)-vPosition)),0.0),3.0);
                float spec=pow(max(dot(n,normalize(light+normalize(vec3(0,0,7)-vPosition))),0.0),48.0)*gloss;
                float fall=clamp((.55-vLocal.y)/2.45,0.0,1.0);float hem=smoothstep(.50,1.0,fall);
                float angle=atan(-vLocal.z/.76,vLocal.x);float hemLine=-1.76+.13*cos(7.0*angle+.65)+.035*cos(3.0*angle);
                float edge=smoothstep(-.008,.055,vLocal.y-hemLine);
                float alpha=mix(1.0,(.96-.18*hem)*edge,uTransparency*uCloth*hem)*uPresence;
                // Same fold shading as the desktop's Blender cloth: the valleys between folds sit in shade.
                float valley=(.5-.5*cos(7.0*angle+.65*fall))*smoothstep(.12,.80,fall);
                float cavity=valley*.065;
                vec3 pearlHue=mix(vec3(.76,.88,1.0),vec3(1.0,.82,.94),.5+.5*sin(angle*2.0+fall*2.0));
                vec3 pearl=mix(base,base*vec3(.77,.84,1.0),hem*.40)*(1.0-cavity);
                pearl=mix(pearl,pearl*pearlHue,(.06+.18*hem)*rim);
                float cheek=exp(-pow((abs(vLocal.x)-.405)/.15,2.0)-pow((vLocal.y-.49)/.085,2.0))*smoothstep(.35,.55,vLocal.z);
                pearl=mix(pearl,vec3(1.0,.37,.49),cheek*.49);
                base=mix(base,pearl,uCloth);
                // Desktop lighting: a soft back light outlines the silhouette, and undersides
                // (arms, chin, the roll of the hem) get the contact shade its ambient occlusion gives.
                float back=max(dot(n,normalize(vec3(.25,.55,-1.0))),0.0)*rim;
                float under=smoothstep(.05,.70,-n.y)*uCloth;
                vec3 lighting=(vec3(.43+.50*diffuse)+uAccent*fill*.08)*(1.0-valley*.16*uCloth)*(1.0-under*.16)+vec3(1.0,.97,.95)*back*.38*uCloth;
                float sheen=pow(1.0-abs(dot(n,normalize(vec3(0,0,7)-vPosition))),3.0)*.045;
                gl_FragColor=vec4(base*lighting+uAccent*rim*.075+vec3(spec*.65)+(base*(uGlow+sheen)+pearlHue*rim*(.025+.035*hem))*uCloth,alpha);
            }
        """.trimIndent()
    }
}
