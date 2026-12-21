package com.wireguard.android.widget

/** One touch stream for a remote pointer, including remotes unable to hold OK and arrows together. */
internal class TvPointerGesture(private val now: () -> Long, private val emit: (Action, Float, Float, Long) -> Unit) {
    enum class Action { DOWN, MOVE, UP, CANCEL }
    var x = 0f; private set
    var y = 0f; private set
    var holding = false; private set
    private var initialized = false
    private var downTime = 0L
    fun bounds(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (!initialized) { x = width/2f; y = height/2f; initialized = true }
        x = x.coerceIn(0f,(width-1).toFloat()); y = y.coerceIn(0f,(height-1).toFloat())
    }
    fun move(dx: Float, dy: Float, width: Int, height: Int) {
        bounds(width,height); x += dx; y += dy; bounds(width,height)
        if (holding) emit(Action.MOVE,x,y,downTime)
    }
    fun press() { if (holding || !initialized) return; holding=true; downTime=now(); emit(Action.DOWN,x,y,downTime) }
    fun release() = finish(Action.UP)
    fun cancel() = finish(Action.CANCEL)
    private fun finish(action: Action) { if (!holding) return; holding=false; emit(action,x,y,downTime) }
}
