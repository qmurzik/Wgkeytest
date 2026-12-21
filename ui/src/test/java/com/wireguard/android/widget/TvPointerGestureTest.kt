package com.wireguard.android.widget

import org.junit.Assert.*
import org.junit.Test

class TvPointerGestureTest {
    private data class Touch(val action: TvPointerGesture.Action,val x: Float,val y: Float,val time: Long)
    private var time=10L
    private val events=mutableListOf<Touch>()
    private val pointer=TvPointerGesture({time}) {a,x,y,t -> events+=Touch(a,x,y,t)}
    @Test fun `drag keeps one stream through arrow movement and releases at final position`() {
        pointer.bounds(100,100);pointer.press();time=50;pointer.move(20f,-10f,100,100);time=100;pointer.release()
        assertEquals(listOf(TvPointerGesture.Action.DOWN,TvPointerGesture.Action.MOVE,TvPointerGesture.Action.UP),events.map {it.action})
        assertTrue(events.all {it.time==10L});assertEquals(70f,events.last().x,0f);assertEquals(40f,events.last().y,0f);assertFalse(pointer.holding)
    }
    @Test fun `late key up after cancellation cannot click the next page`() {
        pointer.bounds(100,100);pointer.press();pointer.press();pointer.cancel();pointer.release()
        assertEquals(listOf(TvPointerGesture.Action.DOWN,TvPointerGesture.Action.CANCEL),events.map {it.action})
    }
    @Test fun `cursor moves without web focus and remains within resized bounds`() {
        pointer.bounds(100,100);pointer.move(1000f,-1000f,100,100)
        assertEquals(99f,pointer.x,0f);assertEquals(0f,pointer.y,0f);pointer.bounds(40,40);assertEquals(39f,pointer.x,0f);assertTrue(events.isEmpty())
    }
}
