package com.nexor.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.KeyEvent
import kotlin.math.hypot
import kotlin.math.min

/**
 * Optional transparent touch-control overlay for the Android graphics host.
 * It exercises the same joystick/action/mouse event path intended for a game
 * backend, but does not pretend to be a Minecraft-specific LWJGL adapter.
 */
internal class AndroidVirtualGamepadView(
    context: Context,
    private val input: AndroidGameInputAdapter
) : View(context) {
    private enum class Target { JOYSTICK, JUMP, INVENTORY, SNEAK, LOOK }
    private data class PointerState(val target: Target, var x: Float, var y: Float)

    private val density = resources.displayMetrics.density
    private val pointers = mutableMapOf<Int, PointerState>()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(92, 8, 20, 17)
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 85, 227, 154)
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        isFakeBoldText = true
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 85, 227, 154)
        style = Paint.Style.FILL
    }

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(false)
        setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val joystick = joystickCenter()
        val radius = joystickRadius()
        canvas.drawCircle(joystick.first, joystick.second, radius, fillPaint)
        canvas.drawCircle(joystick.first, joystick.second, radius, strokePaint)
        val movement = pointers.values.firstOrNull { it.target == Target.JOYSTICK }
        val knobX = movement?.x ?: joystick.first
        val knobY = movement?.y ?: joystick.second
        canvas.drawCircle(
            knobX.coerceIn(joystick.first - radius, joystick.first + radius),
            knobY.coerceIn(joystick.second - radius, joystick.second + radius),
            radius * 0.36f,
            knobPaint
        )
        canvas.drawText("W  A  S  D", joystick.first, joystick.second + radius + 20f * density, textPaint)

        drawAction(canvas, jumpCenter(), actionRadius(), "JUMP")
        drawAction(canvas, inventoryCenter(), actionRadius() * .82f, "E")
        drawAction(canvas, sneakCenter(), actionRadius() * .82f, "SHIFT")
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        requestFocus()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                pointerDown(
                    event.getPointerId(index),
                    event.getX(index),
                    event.getY(index),
                    event.actionMasked
                )
            }
            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    pointerMove(
                        event.getPointerId(index),
                        event.getX(index),
                        event.getY(index)
                    )
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                pointerUp(
                    event.getPointerId(index),
                    event.getX(index),
                    event.getY(index),
                    event.actionMasked
                )
            }
            MotionEvent.ACTION_CANCEL -> {
                input.recordTouch(
                    AndroidGameInputAdapter.ACTION_CANCEL,
                    0f,
                    0f,
                    -1
                )
                input.releaseAll()
                pointers.clear()
            }
        }
        invalidate()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        input.setActionKey(keyCode, true)
        input.recordCharacter(event.unicodeChar)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        input.setActionKey(keyCode, false)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL) {
            input.onScroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            )
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onDetachedFromWindow() {
        input.releaseAll()
        pointers.clear()
        super.onDetachedFromWindow()
    }

    private fun pointerDown(id: Int, x: Float, y: Float, action: Int) {
        val target = targetAt(x, y)
        pointers[id] = PointerState(target, x, y)
        when (target) {
            Target.JOYSTICK -> {
                input.recordTouch(action, x, y, id)
                updateJoystick(x, y)
            }
            Target.JUMP -> pressAction(KeyEvent.KEYCODE_SPACE, x, y, id, action)
            Target.INVENTORY -> pressAction(KeyEvent.KEYCODE_E, x, y, id, action)
            Target.SNEAK -> pressAction(KeyEvent.KEYCODE_SHIFT_LEFT, x, y, id, action)
            Target.LOOK -> input.onTouch(action, x, y, id)
        }
    }

    private fun pointerMove(id: Int, x: Float, y: Float) {
        val pointer = pointers[id] ?: return
        pointer.x = x
        pointer.y = y
        when (pointer.target) {
            Target.JOYSTICK -> {
                input.recordTouch(AndroidGameInputAdapter.ACTION_MOVE, x, y, id)
                updateJoystick(x, y)
            }
            Target.LOOK -> input.onTouch(AndroidGameInputAdapter.ACTION_MOVE, x, y, id)
            Target.JUMP, Target.INVENTORY, Target.SNEAK -> {
                input.recordTouch(AndroidGameInputAdapter.ACTION_MOVE, x, y, id)
            }
        }
    }

    private fun pointerUp(id: Int, x: Float, y: Float, action: Int) {
        val pointer = pointers.remove(id) ?: return
        when (pointer.target) {
            Target.JOYSTICK -> {
                input.recordTouch(action, x, y, id)
                input.updateJoystick(0f, 0f)
            }
            Target.JUMP -> releaseAction(KeyEvent.KEYCODE_SPACE, x, y, id, action)
            Target.INVENTORY -> releaseAction(KeyEvent.KEYCODE_E, x, y, id, action)
            Target.SNEAK -> releaseAction(KeyEvent.KEYCODE_SHIFT_LEFT, x, y, id, action)
            Target.LOOK -> input.onTouch(action, x, y, id)
        }
    }

    private fun pressAction(keyCode: Int, x: Float, y: Float, id: Int, action: Int) {
        input.recordTouch(action, x, y, id)
        input.setActionKey(keyCode, true)
    }

    private fun releaseAction(keyCode: Int, x: Float, y: Float, id: Int, action: Int) {
        input.recordTouch(action, x, y, id)
        input.setActionKey(keyCode, false)
    }

    private fun updateJoystick(x: Float, y: Float) {
        val center = joystickCenter()
        val radius = joystickRadius()
        val dx = ((x - center.first) / radius).coerceIn(-1f, 1f)
        val dy = ((y - center.second) / radius).coerceIn(-1f, 1f)
        input.updateJoystick(dx, dy)
    }

    private fun targetAt(x: Float, y: Float): Target {
        val joystick = joystickCenter()
        if (distance(x, y, joystick.first, joystick.second) <= joystickRadius() * 1.25f) {
            return Target.JOYSTICK
        }
        val jump = jumpCenter()
        if (distance(x, y, jump.first, jump.second) <= actionRadius()) return Target.JUMP
        val inventory = inventoryCenter()
        if (distance(x, y, inventory.first, inventory.second) <= actionRadius()) return Target.INVENTORY
        val sneak = sneakCenter()
        if (distance(x, y, sneak.first, sneak.second) <= actionRadius()) return Target.SNEAK
        return Target.LOOK
    }

    private fun drawAction(canvas: Canvas, center: Pair<Float, Float>, radius: Float, label: String) {
        canvas.drawCircle(center.first, center.second, radius, fillPaint)
        canvas.drawCircle(center.first, center.second, radius, strokePaint)
        canvas.drawText(label, center.first, center.second + textPaint.textSize * .35f, textPaint)
    }

    private fun joystickCenter() = Pair(width * .18f, height * .78f)
    private fun jumpCenter() = Pair(width * .86f, height * .72f)
    private fun inventoryCenter() = Pair(width * .93f, height * .48f)
    private fun sneakCenter() = Pair(width * .72f, height * .86f)
    private fun joystickRadius() = min(width, height) * .13f
    private fun actionRadius() =  thirtySixDp()

    private fun thirtySixDp() = 38f * density

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float =
        hypot(x1 - x2, y1 - y2)
}
