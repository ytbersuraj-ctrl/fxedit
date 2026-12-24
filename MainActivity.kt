package com.example.fxedit

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.util.Log
import android.view.Surface
import android.view.View
import android.widget.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : Activity() {
    private lateinit var view: GLSurfaceView
    private val fx = FxRenderer { s -> runOnUiThread { surface = s; startPlayer() } }
    private var surface: Surface? = null
    private var player: MediaPlayer? = null
    private var uri: Uri? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        view = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setRenderer(fx) }
        val left = column()
        left.addView(button("Import video") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), 1)
        })
        Shaders.effects.forEachIndexed { i, e -> left.addView(button(e.first) { fx.index = i }) }
        val right = column()
        right.addView(button("Play / Pause") {
            player?.let { if (it.isPlaying) it.pause() else it.start() }
        })
        slider(right, "Amount", 50) { fx.amount = it }
        slider(right, "Size", 50) { fx.size = it }
        slider(right, "Mix with source", 0) { fx.mix = it }
        val root = LinearLayout(this)
        root.setBackgroundColor(Color.parseColor("#0F1115"))
        root.addView(ScrollView(this).apply { addView(left) }, LinearLayout.LayoutParams(0, -1, 22f))
        root.addView(view, LinearLayout.LayoutParams(0, -1, 54f))
        root.addView(ScrollView(this).apply { addView(right) }, LinearLayout.LayoutParams(0, -1, 24f))
        setContentView(root)
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(8, 8, 8, 8)
    }
    private fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
    private fun slider(box: LinearLayout, name: String, start: Int, f: (Float) -> Unit) {
        box.addView(TextView(this).apply { text = name; setTextColor(Color.WHITE) })
        box.addView(SeekBar(this).apply {
            progress = start
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) = f(p / 100f)
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
    }

    private fun startPlayer() {
        val s = surface ?: return
        val u = uri ?: return
        player?.release()
        player = MediaPlayer().apply {
            try {
                setDataSource(this@MainActivity, u)
                setSurface(s)
                isLooping = true
                setOnVideoSizeChangedListener { _, w, h -> fx.videoW = w; fx.videoH = h }
                setOnPreparedListener { it.start() }
                prepareAsync()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Cannot open video", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (res == RESULT_OK) { uri = data?.data; startPlayer() }
    }
    override fun onResume() {
        super.onResume()
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        view.onResume()
    }
    override fun onPause() {
        player?.release(); player = null; surface = null
        view.onPause(); super.onPause()
    }
}

class FxRenderer(private val onSurface: (Surface) -> Unit) : GLSurfaceView.Renderer {
    @Volatile var index = 0
    @Volatile var amount = 0.5f
    @Volatile var size = 0.5f
    @Volatile var mix = 0f
    @Volatile var videoW = 16
    @Volatile var videoH = 9
    private var tex = 0
    private var w = 1
    private var h = 1
    private var st: SurfaceTexture? = null
    private val programs = HashMap<Int, Int>()
    private val matrix = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        programs.clear()
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        tex = ids[0]
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T))
            glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GL_CLAMP_TO_EDGE)
        glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        st = SurfaceTexture(tex).also { onSurface(Surface(it)) }
    }
    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { w = width; h = height }

    override fun onDrawFrame(g: GL10?) {
        val s = st ?: return
        s.updateTexImage()
        s.getTransformMatrix(matrix)
        glViewport(0, 0, w, h)
        glClear(GL_COLOR_BUFFER_BIT)
        val asp = videoW.toFloat() / videoH.coerceAtLeast(1)
        val vw = minOf(w, (h * asp).toInt())
        val vh = (vw / asp).toInt()
        glViewport((w - vw) / 2, (h - vh) / 2, vw, vh)
        val i = index
        val p = programs.getOrPut(i) { build(Shaders.fragment(i)) }
        glUseProgram(p)
        fun set(n: String, v: Float) = glUniform1f(glGetUniformLocation(p, n), v)
        set("amt", amount); set("size", size); set("mixv", mix); set("asp", asp)
        set("time", (System.currentTimeMillis() % 60000) / 1000f)
        glUniformMatrix4fv(glGetUniformLocation(p, "m"), 1, false, matrix, 0)
        val a = glGetAttribLocation(p, "a")
        glEnableVertexAttribArray(a)
        glVertexAttribPointer(a, 2, GL_FLOAT, false, 0, quad)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun build(frag: String): Int {
        val p = glCreateProgram()
        for ((type, src) in listOf(GL_VERTEX_SHADER to Shaders.VERTEX, GL_FRAGMENT_SHADER to frag)) {
            val s = glCreateShader(type)
            glShaderSource(s, src)
            glCompileShader(s)
            val ok = IntArray(1)
            glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e("FX", glGetShaderInfoLog(s))
            glAttachShader(p, s)
        }
        glLinkProgram(p)
        return p
        
    }
}
