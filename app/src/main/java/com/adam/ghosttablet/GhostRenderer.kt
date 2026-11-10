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
    val mouthOpen:Float=-1f,val mouthWide:Float=0f)

/** GLES 2 renderer: real meshes, depth, lit normals and a deforming cloth sheet. */
internal class GhostRenderer(private val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var appearance = GhostAppearance()
    private data class GpuMesh(val buffer: java.nio.FloatBuffer, val indices: java.nio.ShortBuffer, val count: Int)
    private val meshes=HashMap<String,GpuMesh>()
    private val motion=GhostMotion()
    @Volatile var performing=false; private set
    private var epoch=SystemClock.elapsedRealtime()
    private var program=0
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
    private var time=0f; private var wave=0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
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
            listOf("uMvp","uModel","uNormal","uColor","uAccent","uTime","uCloth","uWave","uGloss").forEach {
                uniforms[it]=glGetUniformLocation(program,it)
            }
            pos=glGetAttribLocation(program,"aPosition"); normal=glGetAttribLocation(program,"aNormal")
            meshes.clear()
            mapOf("cloth" to GhostMesh.cloth(), "sphere" to GhostMesh.sphere(), "cone" to GhostMesh.cone()).forEach { (name,m) ->
                val b=ByteBuffer.allocateDirect(m.vertices.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(m.vertices); position(0) }
                val i=ByteBuffer.allocateDirect(m.indices.size*2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(m.indices); position(0) }
                meshes[name]=GpuMesh(b,i,m.indices.size)
            }
            glEnable(GL_DEPTH_TEST); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA)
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
        val a=appearance; time=(SystemClock.elapsedRealtime()-epoch)/1000f
        val tall=a.accessory in setOf("witch_hat","santa_hat","party_hat","bunny_ears","beanie")
        val half=if(tall) 2.05f else 1.38f
        val hh=max(half,1.65f/aspect); val hw=hh*aspect
        Matrix.orthoM(projection,0,-hw,hw,-hh,hh,1f,12f); Matrix.multiplyMM(vp,0,projection,0,camera,0)
        val p=motion.frame(time,a.state,a.season); wave=p.wave
        performing=motion.trick.isNotEmpty()
        Matrix.setIdentityM(parent,0); Matrix.translateM(parent,0,p.x,p.y,0f)
        Matrix.rotateM(parent,0,p.roll+a.bank,0f,0f,1f); Matrix.rotateM(parent,0,p.yaw+a.flightYaw,0f,1f,0f); Matrix.rotateM(parent,0,p.pitch+a.flightPitch,1f,0f,0f)
        Matrix.scaleM(parent,0,1+p.squash*.05f,1+sin(time*1.35f)*.009f-p.squash*.07f,1f)
        glUseProgram(program)
        glUniform1f(u("uTime"),time); glUniform1f(u("uWave"),wave)
        glUniform3f(u("uAccent"),Color.red(a.accent)/255f,Color.green(a.accent)/255f,Color.blue(a.accent)/255f)
        part("cloth",0f,0f,0f,1f,1f,1f,white,cloth=true)
        for(s in listOf(-1,1)) {
            val x=s*.27f+p.gazeX
            part("sphere",x,.36f+p.gazeY,.52f,.080f,.118f*p.blink,.038f,black,gloss=1f)
            if(p.blink>.3f) part("sphere",x-.02f,.40f+p.gazeY,.56f,.018f,.024f,.013f,Color.WHITE)
            part("sphere",s*.43f,.08f,.50f,.105f,.045f,.025f,pink)
        }
        if(a.state=="speaking") {
            val opening=if(a.mouthOpen>=0f) a.mouthOpen else a.level
            part("sphere",0f,-.08f,.56f,.075f+.035f*a.mouthWide,.006f+.09f*opening,.014f,black)
        } else if(a.state in setOf("thinking","connecting","processing")) {
            part("sphere",0f,-.08f,.56f,.035f,.035f,.014f,black)
        } else for(i in 0..18) {
            val t=PI.toFloat()*(.12f+.76f*i/18)
            part("sphere",cos(t)*.10f,-.04f-sin(t)*(if(a.state=="listening") .03f else .07f),.56f,.012f,.012f,.010f,black)
        }
        accessories(a.accessory,a.accent)
        // Existing SeasonParticles remains responsible for holiday effects.
    }
    private fun u(name: String)=uniforms.getValue(name)
    private fun part(mesh: String,x: Float,y: Float,z: Float,sx: Float,sy: Float,sz: Float,color: Int,
                     rotation: Float=0f,gloss: Float=0f,cloth: Boolean=false) {
        val m=meshes.getValue(mesh)
        System.arraycopy(parent,0,model,0,16); Matrix.translateM(model,0,x,y,z)
        if(rotation!=0f) Matrix.rotateM(model,0,rotation,0f,0f,1f)
        Matrix.scaleM(model,0,sx,sy,sz); Matrix.multiplyMM(mvp,0,vp,0,model,0)
        Matrix.invertM(inverse,0,model,0)
        for(r in 0..2) for(c in 0..2) normals[c*3+r]=inverse[r*4+c]
        glUniformMatrix4fv(u("uMvp"),1,false,mvp,0); glUniformMatrix4fv(u("uModel"),1,false,model,0)
        glUniformMatrix3fv(u("uNormal"),1,false,normals,0)
        glUniform4f(u("uColor"),Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f,1f)
        glUniform1f(u("uCloth"),if(cloth) 1f else 0f); glUniform1f(u("uGloss"),gloss)
        m.buffer.position(0); glVertexAttribPointer(pos,3,GL_FLOAT,false,24,m.buffer); glEnableVertexAttribArray(pos)
        m.buffer.position(3); glVertexAttribPointer(normal,3,GL_FLOAT,false,24,m.buffer); glEnableVertexAttribArray(normal)
        m.indices.position(0); glDrawElements(GL_TRIANGLES,m.count,GL_UNSIGNED_SHORT,m.indices)
    }
    private fun accessories(kind: String, accent: Int) {
        fun ball(x:Float,y:Float,z:Float,sx:Float,sy:Float,sz:Float,c:Int)=part("sphere",x,y,z,sx,sy,sz,c)
        when(kind) {
            "witch_hat" -> { ball(0f,1.13f,0f,.55f,.025f,.43f,dark); part("cone",0f,1.14f,0f,.34f,.62f,.32f,dark,10f); ball(0f,1.21f,.01f,.31f,.04f,.30f,accent) }
            "santa_hat" -> { part("cone",0f,1.13f,0f,.36f,.61f,.33f,red,16f); ball(0f,1.12f,0f,.41f,.055f,.36f,Color.WHITE); ball(-.17f,1.72f,0f,.09f,.09f,.09f,Color.WHITE) }
            "party_hat" -> { part("cone",0f,1.10f,0f,.29f,.65f,.29f,accent); ball(0f,1.76f,0f,.065f,.065f,.065f,pink) }
            "bunny_ears" -> for(s in listOf(-1,1)) { ball(s*.22f,1.40f,0f,.11f,.39f,.08f,Color.WHITE); ball(s*.22f,1.40f,.075f,.06f,.30f,.02f,pink) }
            "beanie" -> { ball(0f,1.12f,0f,.41f,.19f,.36f,accent); ball(0f,1.05f,0f,.42f,.04f,.37f,Color.WHITE); ball(0f,1.37f,0f,.085f,.085f,.085f,Color.WHITE) }
            "sunglasses" -> { for(s in listOf(-1,1)) ball(s*.27f,.36f,.59f,.19f,.14f,.03f,dark); ball(0f,.36f,.60f,.28f,.015f,.02f,dark) }
            "bow_tie" -> { ball(-.1f,-.27f,.58f,.12f,.075f,.03f,accent); ball(.1f,-.27f,.58f,.12f,.075f,.03f,accent); ball(0f,-.27f,.61f,.05f,.05f,.035f,accent) }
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
    }
    companion object {
        private val VERTEX="""
            attribute vec3 aPosition; attribute vec3 aNormal;
            uniform mat4 uMvp; uniform mat4 uModel; uniform mat3 uNormal;
            uniform float uTime; uniform mediump float uCloth; uniform float uWave;
            varying mediump vec3 vNormal; varying mediump vec3 vPosition;
            vec3 drape(vec3 p) {
                float fall=1.0-smoothstep(-0.95,0.24,p.y);
                float side=smoothstep(0.55,1.35,abs(p.x));
                float w=fall*fall+side*0.35;
                p.x+=w*0.025*sin(uTime*1.7+p.y*3.1);
                p.z+=w*0.032*sin(uTime*2.1+p.x*4.0+p.y*2.0);
                p.y+=w*0.025*sin(uTime*1.9+p.x*3.4)+side*smoothstep(0.0,0.6,p.x)*uWave*0.28;
                return p;
            }
            void main() {
                vec3 p=aPosition; vec3 n=aNormal;
                if(uCloth>0.5) {
                    vec3 t=normalize(cross(n,abs(n.y)<0.9?vec3(0,1,0):vec3(1,0,0)));
                    vec3 b=cross(n,t); p=drape(aPosition);
                    n=normalize(cross(drape(aPosition+t*0.002)-p,drape(aPosition+b*0.002)-p));
                }
                vNormal=normalize(uNormal*n); vPosition=(uModel*vec4(p,1)).xyz;
                gl_Position=uMvp*vec4(p,1);
            }
        """.trimIndent()
        private val FRAGMENT="""
            precision mediump float;
            uniform vec4 uColor; uniform vec3 uAccent; uniform float uCloth; uniform float uGloss;
            varying vec3 vNormal; varying vec3 vPosition;
            void main() {
                vec3 n=normalize(vNormal);
                if(!gl_FrontFacing) n=-n;
                vec3 light=normalize(vec3(-0.5,0.8,1.0));
                float diffuse=max(dot(n,light),0.0);
                vec3 base=mix(uColor.rgb,mix(uColor.rgb,uAccent,0.07),uCloth);
                float rim=pow(1.0-max(dot(n,normalize(vec3(0,0,7)-vPosition)),0.0),3.0);
                float spec=pow(max(dot(n,normalize(light+normalize(vec3(0,0,7)-vPosition))),0.0),48.0)*uGloss;
                gl_FragColor=vec4(base*(0.40+0.60*diffuse)+uAccent*rim*0.10+vec3(spec*.7),1.0);
            }
        """.trimIndent()
    }
}






