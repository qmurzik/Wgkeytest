package com.wireguard.android.widget

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.wireguard.android.R
import com.wireguard.android.util.tvRemoteFocus

/** Native overlay owns pointer focus; key routing never depends on Chromium/iframe focus. */
class TvWebControls(private val web: WebView, onMode: ((Boolean) -> Unit)? = null) {
    private var active = false
    private var drag = false
    private var generation = 0
    private var swipeTime: Long? = null
    private var swipeX = 0f
    private var swipeY = 0f
    private val pointer = TvPointerGesture(SystemClock::uptimeMillis) { action,x,y,time ->
        touch(when(action) {
            TvPointerGesture.Action.DOWN -> MotionEvent.ACTION_DOWN
            TvPointerGesture.Action.MOVE -> MotionEvent.ACTION_MOVE
            TvPointerGesture.Action.UP -> MotionEvent.ACTION_UP
            TvPointerGesture.Action.CANCEL -> MotionEvent.ACTION_CANCEL
        },x,y,time)
    }
    private val cursor = object : View(web.context) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            if (!active) return
            val d=resources.displayMetrics.density
            paint.style=Paint.Style.STROKE; paint.strokeWidth=3*d; paint.color=Color.BLACK
            canvas.drawCircle(pointer.x,pointer.y,12*d,paint)
            paint.color=if(pointer.holding) Color.YELLOW else Color.WHITE
            canvas.drawCircle(pointer.x,pointer.y,9*d,paint)
            paint.style=Paint.Style.FILL; canvas.drawCircle(pointer.x,pointer.y,2*d,paint)
        }
    }
    private val tools = LinearLayout(web.context).apply { orientation=LinearLayout.HORIZONTAL }
    private val modes = LinearLayout(web.context).apply { orientation=LinearLayout.HORIZONTAL }
    private lateinit var cursorButton: View
    private lateinit var panelButton: View

    init {
        val parent=web.parent as LinearLayout
        val index=parent.indexOfChild(web); val params=web.layoutParams
        parent.removeView(web)
        val host=FrameLayout(web.context)
        parent.addView(host,index,params)
        host.addView(web,FrameLayout.LayoutParams(-1,-1)); host.addView(cursor,FrameLayout.LayoutParams(-1,-1))
        cursor.isClickable=false; cursor.elevation=16*web.resources.displayMetrics.density
        parent.addView(modes,0,LinearLayout.LayoutParams(-1,-2))
        parent.addView(tools,1,LinearLayout.LayoutParams(-1,-2))
        fun button(row: LinearLayout, label: Int, click: () -> Unit) = AppCompatButton(web.context).apply {
            setText(label); tvRemoteFocus(); setOnClickListener { click() }
            row.addView(this,LinearLayout.LayoutParams(0,-2,1f))
        }
        if(onMode!=null) {
            button(modes,R.string.wgkt_vk_qr) { selectMode(true); onMode(true) }
            button(modes,R.string.wgkt_vk_phone) { selectMode(false); onMode(false) }
        }
        panelButton=button(modes,R.string.wgkt_controls) {
            stopPointer(); tools.isVisible=!tools.isVisible
            if(tools.isVisible) cursorButton.requestFocus()
        }
        button(tools,R.string.wgkt_fields) { stopPointer(); web.requestFocus() }
        cursorButton=button(tools,R.string.wgkt_cursor) { startPointer(false) }
        button(tools,R.string.wgkt_drag) { startPointer(true) }
        button(tools,R.string.wgkt_keyboard) {
            stopPointer(); web.requestFocus()
            if(web.onCheckIsTextEditor()) web.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(web,InputMethodManager.SHOW_IMPLICIT)
            else Toast.makeText(web.context,R.string.wgkt_select_field,Toast.LENGTH_SHORT).show()
        }
        button(tools,R.string.wgkt_up) { swipe(false) }; button(tools,R.string.wgkt_down) { swipe(true) }
        tools.isVisible=onMode==null
        web.isFocusable=true; web.isFocusableInTouchMode=true
        web.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,oright,ob ->
            if(r-l!=oright-ol || b-t!=ob-ot) cancelGesture()
            pointer.bounds(web.width,web.height); cursor.invalidate()
        }
    }
    fun selectMode(desktop: Boolean) { stopPointer(); tools.isVisible=!desktop }
    private fun startPointer(drag: Boolean) {
        cancelGesture(); this.drag=drag; active=true
        pointer.bounds(web.width,web.height)
        cursor.isFocusable=true; cursor.isFocusableInTouchMode=true; cursor.requestFocus(); cursor.invalidate()
        Toast.makeText(web.context,if(drag) R.string.wgkt_drag_hint else R.string.wgkt_pointer_hint,Toast.LENGTH_LONG).show()
    }
    private fun stopPointer() { cancelGesture(); active=false; cursor.isFocusable=false; cursor.isFocusableInTouchMode=false; cursor.invalidate() }
    fun cancelGesture() {
        generation++
        swipeTime?.let { touch(MotionEvent.ACTION_CANCEL,swipeX,swipeY,it) }; swipeTime=null
        pointer.cancel(); cursor.invalidate()
    }
    private fun focusPanel() { (if(cursorButton.isShown) cursorButton else panelButton).requestFocus() }
    fun handleBack(): Boolean {
        if(pointer.holding) { cancelGesture(); return true }
        if(!active && !web.hasFocus()) return false
        stopPointer(); focusPanel(); return true
    }
    fun dispatch(event: KeyEvent): Boolean {
        if(event.keyCode==KeyEvent.KEYCODE_MENU && (active||web.hasFocus()||panelButton.hasFocus())) {
            if(event.action==KeyEvent.ACTION_DOWN) { stopPointer(); focusPanel() }; return true
        }
        if(ViewCompat.getRootWindowInsets(web)?.isVisible(WindowInsetsCompat.Type.ime())==true) { pointer.cancel(); return false }
        if(active) {
            when(event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if(event.action==KeyEvent.ACTION_DOWN) {
                        val step=(if(event.repeatCount>12) 18 else if(event.repeatCount>3) 10 else 5)*web.resources.displayMetrics.density
                        pointer.move(when(event.keyCode) {KeyEvent.KEYCODE_DPAD_LEFT -> -step; KeyEvent.KEYCODE_DPAD_RIGHT -> step; else -> 0f},
                            when(event.keyCode) {KeyEvent.KEYCODE_DPAD_UP -> -step; KeyEvent.KEYCODE_DPAD_DOWN -> step; else -> 0f},web.width,web.height)
                        cursor.invalidate()
                    }; return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_BUTTON_A -> {
                    if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0) {
                        pointer.bounds(web.width,web.height)
                        if(drag && pointer.holding) pointer.release() else pointer.press()
                    } else if(event.action==KeyEvent.ACTION_UP && !drag) pointer.release()
                    cursor.invalidate(); return true
                }
            }; return false
        }
        if(!web.hasFocus()) return false
        if(event.keyCode==KeyEvent.KEYCODE_DPAD_UP||event.keyCode==KeyEvent.KEYCODE_DPAD_DOWN) {
            val shift=if(event.keyCode==KeyEvent.KEYCODE_DPAD_UP) KeyEvent.META_SHIFT_ON else 0
            web.dispatchKeyEvent(KeyEvent(event.downTime,event.eventTime,event.action,KeyEvent.KEYCODE_TAB,event.repeatCount,shift,event.deviceId,event.scanCode,event.flags,event.source))
            return true
        }; return false
    }
    private fun touch(action: Int,x: Float,y: Float,time: Long) {
        val props=MotionEvent.PointerProperties().apply { id=0; toolType=MotionEvent.TOOL_TYPE_FINGER }
        val coords=MotionEvent.PointerCoords().apply { this.x=x; this.y=y; pressure=if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL) 0f else 1f; size=.1f }
        val event=MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,1,arrayOf(props),arrayOf(coords),0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
        try { web.dispatchTouchEvent(event) } finally { event.recycle() }
    }
    private fun swipe(down: Boolean) {
        if(web.height<30) return
        stopPointer(); val seq=generation; val time=SystemClock.uptimeMillis()
        val from=web.height*if(down) .78f else .22f; val to=web.height*if(down) .22f else .78f
        repeat(9) { step -> web.postDelayed({
            if(!web.isAttachedToWindow||seq!=generation) return@postDelayed
            swipeX=web.width/2f; swipeY=from+(to-from)*step/8
            if(step==0) swipeTime=time
            touch(when(step) {0 -> MotionEvent.ACTION_DOWN;8 -> MotionEvent.ACTION_UP;else -> MotionEvent.ACTION_MOVE},swipeX,swipeY,time)
            if(step==8) swipeTime=null
        },step*25L) }
    }
}
