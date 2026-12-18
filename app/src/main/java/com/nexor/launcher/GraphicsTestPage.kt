package com.nexor.launcher

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import android.view.ViewGroup
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private val GraphicsPanel = Color(0xFF151F1C)
private val GraphicsMuted = Color(0xFF9BAAA3)
private val GraphicsGreen = Color(0xFF55E39A)

/**
 * Diagnostics surface only: creates a real Android EGL/GLES 3 context and
 * renders a test triangle. This is not yet the Minecraft LWJGL/GLFW adapter.
 */
@Composable
fun GraphicsTestPage() {
    var info by remember { mutableStateOf("Открываем OpenGL ES 3…") }
    var inputInfo by remember { mutableStateOf("Коснись поверхности, чтобы проверить очередь ввода.") }
    var audioInfo by remember { mutableStateOf("Проверяем OpenAL…") }
    LaunchedEffect(Unit) {
        audioInfo = withContext(Dispatchers.IO) {
            runCatching { JavaRuntimeBridge.probeOpenAlOutput() }
                .getOrElse { "ERROR: ${it.message ?: it.javaClass.simpleName}" }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val gameInput = remember(context) {
        AndroidGameInputAdapter(
            keySink = { keyCode, action -> runCatching { JavaRuntimeBridge.pushKeyEvent(keyCode, action) } },
            touchSink = { action, x, y, pointerId ->
                runCatching { JavaRuntimeBridge.pushTouchEvent(action, x, y, pointerId) }
            },
            mouseMoveSink = { dx, dy, x, y ->
                runCatching { JavaRuntimeBridge.pushMouseMotionEvent(dx, dy, x, y) }
            },
            mouseButtonSink = { button, action, x, y ->
                runCatching { JavaRuntimeBridge.pushMouseButtonEvent(button, action, x, y) }
            },
            scrollSink = { horizontal, vertical ->
                runCatching { JavaRuntimeBridge.pushScrollEvent(horizontal, vertical) }
            },
            characterSink = { codePoint ->
                runCatching { JavaRuntimeBridge.pushCharacterEvent(codePoint) }
            }
        )
    }
    val hostView = remember(context, gameInput) {
        AndroidLwjgl3SurfaceHost(
            context,
            gameInput,
            GraphicsProbeRenderer(
                onInfo = { message -> info = message },
                onInput = { event -> inputInfo = event }
            )
        )
    }

    DisposableEffect(hostView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> hostView.onResume()
                Lifecycle.Event.ON_PAUSE -> hostView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            hostView.onPause()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ANDROID GRAPHICS HOST", color = Color.White, fontSize = 21.sp)
        Text(
            "Проверка реального EGL-контекста и OpenGL ES на этом устройстве.",
            color = GraphicsMuted,
            fontSize = 12.sp
        )
        Surface(
            color = GraphicsPanel,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            AndroidView(
                factory = { hostView },
                modifier = Modifier.fillMaxWidth().height(270.dp)
            )
        }
        Text(
            "СЕНСОРНОЕ УПРАВЛЕНИЕ",
            color = GraphicsGreen,
            fontSize = 10.sp
        )
        Text(
            "Слева — джойстик. Справа — прыжок, инвентарь и приседание. Проведи пальцем по свободной части экрана, чтобы проверить обзор мышью.",
            color = GraphicsMuted,
            fontSize = 11.sp
        )
        Text("ПОСЛЕДНЕЕ СОБЫТИЕ ВВОДА", color = GraphicsGreen, fontSize = 10.sp)
        Surface(
            color = GraphicsPanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = inputInfo,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(14.dp)
            )
        }
        Text("ANDROID AUDIO / OPENAL", color = GraphicsGreen, fontSize = 10.sp)
        Surface(
            color = GraphicsPanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = audioInfo, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
        }
        Text("РЕЗУЛЬТАТ ПРОВЕРКИ", color = GraphicsGreen, fontSize = 10.sp)
        Surface(
            color = GraphicsPanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = info,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(14.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Android EGL host создаёт отдельный GL-поток и передаёт EGL-дескрипторы; клавиши переводятся в коды GLFW, а ввод попадает в JNI-очередь. Нативный GLFW ABI, совместимость desktop OpenGL и OpenAL ещё не подключены, поэтому Minecraft пока не запускается.",
            color = GraphicsMuted,
            fontSize = 11.sp
        )
    }
}

private class GraphicsProbeView(
    context: Context,
    private val gameInput: AndroidGameInputAdapter,
    onInfo: (String) -> Unit,
    onInput: (String) -> Unit
) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        isFocusable = true
        isFocusableInTouchMode = true
        preserveEGLContextOnPause = true
        setRenderer(GraphicsProbeRenderer(onInfo, onInput))
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 0) {
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                for (index in 0 until event.pointerCount) {
                    gameInput.onTouch(
                        AndroidGameInputAdapter.ACTION_MOVE,
                        event.getX(index),
                        event.getY(index),
                        event.getPointerId(index)
                    )
                }
            } else {
                val index = event.actionIndex.coerceIn(0, event.pointerCount - 1)
                gameInput.onTouch(
                    event.actionMasked,
                    event.getX(index),
                    event.getY(index),
                    event.getPointerId(index)
                )
            }
        }
        requestFocus()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        gameInput.setActionKey(keyCode, true)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        gameInput.setActionKey(keyCode, false)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL) {
            gameInput.onScroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            )
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onDetachedFromWindow() {
        gameInput.releaseAll()
        super.onDetachedFromWindow()
    }
}

private class GraphicsProbeRenderer(
    private val onInfo: (String) -> Unit,
    private val onInput: (String) -> Unit
) : GLSurfaceView.Renderer {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var program = 0
    private var positionBuffer: FloatBuffer? = null
    private var colorBuffer: FloatBuffer? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.08f, 0.07f, 1f)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionBuffer = floatBuffer(
            floatArrayOf(0.0f, 0.68f, -0.68f, -0.52f, 0.68f, -0.52f)
        )
        colorBuffer = floatBuffer(
            floatArrayOf(
                0.30f, 1.00f, 0.65f,
                0.20f, 0.70f, 1.00f,
                0.80f, 0.45f, 1.00f
            )
        )

        val vendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: "неизвестно"
        val renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: "неизвестно"
        val version = GLES20.glGetString(GLES20.GL_VERSION) ?: "неизвестно"
        val shading = GLES20.glGetString(GLES20.GL_SHADING_LANGUAGE_VERSION) ?: "неизвестно"
        val nativeEgl = runCatching { JavaRuntimeBridge.captureCurrentEglContext() }
            .getOrElse { "ERROR: JNI EGL host: ${it.message ?: "ошибка"}" }
        val maxTexture = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0)
        val drawStatus = if (program != 0) "тестовый шейдер собран" else "ошибка компиляции шейдера"
        mainHandler.post {
            onInfo(
                "Поставщик: $vendor\n" +
                    "GPU: $renderer\n" +
                    "OpenGL ES: $version\n" +
                    "GLSL: $shading\n" +
                    "Макс. текстура: ${maxTexture[0]} px\n" +
                    "JNI EGL: $nativeEgl\n" +
                    "Нативная очередь ввода: готова\n" +
                    "Результат: $drawStatus"
            )
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        runCatching { JavaRuntimeBridge.updateGraphicsSurfaceSize(width, height) }
    }

    override fun onDrawFrame(gl: GL10?) {
        var latestInput: String? = null
        for (index in 0 until 64) {
            val event = runCatching { JavaRuntimeBridge.pollInputEvent() }.getOrNull()
                ?: break
            latestInput = event
        }
        latestInput?.let { event ->
            mainHandler.post { onInput(event) }
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (program == 0) return

        GLES20.glUseProgram(program)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val color = GLES20.glGetAttribLocation(program, "aColor")
        val positions = positionBuffer ?: return
        val colors = colorBuffer ?: return

        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(color)
        GLES20.glVertexAttribPointer(color, 3, GLES20.GL_FLOAT, false, 0, colors)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(color)
        GLES20.glUseProgram(0)
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (vertex == 0 || fragment == 0) return 0
        val linked = GLES20.glCreateProgram()
        if (linked == 0) return 0
        GLES20.glAttachShader(linked, vertex)
        GLES20.glAttachShader(linked, fragment)
        GLES20.glLinkProgram(linked)
        val status = IntArray(1)
        GLES20.glGetProgramiv(linked, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (status[0] == 0) {
            val error = GLES20.glGetProgramInfoLog(linked)
            GLES20.glDeleteProgram(linked)
            mainHandler.post { onInfo("Не удалось связать GLES-шейдер: $error") }
            return 0
        }
        return linked
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val error = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            mainHandler.post { onInfo("Не удалось скомпилировать GLES-шейдер: $error") }
            return 0
        }
        return shader
    }

    private companion object {
        const val VERTEX_SHADER = """
            #version 300 es
            layout(location = 0) in vec2 aPosition;
            layout(location = 1) in vec3 aColor;
            out vec3 vColor;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vColor = aColor;
            }
        """

        const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            in vec3 vColor;
            out vec4 outColor;
            void main() {
                outColor = vec4(vColor, 1.0);
            }
        """
    }
}
