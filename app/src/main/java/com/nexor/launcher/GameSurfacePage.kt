package com.nexor.launcher

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val GameSurfacePanel = Color(0xFF151F1C)
private val GameSurfaceMuted = Color(0xFF9BAAA3)
private val GameSurfaceGreen = Color(0xFF55E39A)

/**
 * Diagnostic page for the Android ANativeWindow -> GLFW lifecycle.
 * It deliberately does not start Minecraft; that requires the LWJGL 3
 * Android native bundle and a physical-device game launch test.
 */
@Composable
fun GameSurfacePage() {
    val context = LocalContext.current
    var surfaceInfo by remember { mutableStateOf("Ожидаем Android Surface…") }
    var providerInfo by remember { mutableStateOf("Проверяем MobileGlues…") }

    val gameInput = remember(context) {
        AndroidGameInputAdapter(
            keySink = { keyCode, action ->
                runCatching { JavaRuntimeBridge.pushKeyEvent(keyCode, action) }
            },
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

    LaunchedEffect(Unit) {
        providerInfo = withContext(Dispatchers.IO) {
            val library = File(context.applicationInfo.nativeLibraryDir, "libmobileglues.so")
            if (!library.isFile) {
                "ERROR: MobileGlues не включён в эту сборку APK."
            } else {
                runCatching {
                    JavaRuntimeBridge.prepareAndroidGameGraphics(library.absolutePath)
                }.getOrElse { "ERROR: ${it.message ?: it.javaClass.simpleName}" }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ANDROID GLFW / EGL", color = Color.White, fontSize = 21.sp)
        Text(
            "Проверка настоящего Android-окна, которое GLFW сможет использовать для EGL-контекста.",
            color = GameSurfaceMuted,
            fontSize = 12.sp
        )
        Surface(
            color = GameSurfacePanel,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            AndroidView(
                factory = {
                    AndroidGameSurfaceView(
                        it,
                        gameInput,
                        onStatus = { message -> surfaceInfo = message }
                    )
                },
                modifier = Modifier.fillMaxWidth().height(300.dp)
            )
        }
        Text("OPENGL/EGL PROVIDER", color = GameSurfaceGreen, fontSize = 10.sp)
        Surface(
            color = GameSurfacePanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                providerInfo,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(14.dp)
            )
        }
        Text("ANDROID WINDOW", color = GameSurfaceGreen, fontSize = 10.sp)
        Surface(
            color = GameSurfacePanel,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                surfaceInfo,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(14.dp)
            )
        }
        Text(
            "Это проверка оконного адаптера, а не запуск Minecraft. Игровая JVM пока не подключена к GLFW и MobileGlues; запуск останется закрытым до сборки нативных библиотек LWJGL 3 и проверки реальной игры.",
            color = GameSurfaceMuted,
            fontSize = 11.sp
        )
    }
}
