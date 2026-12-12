package com.gyropad.core
/** Platform-neutral reducer. Android MotionEvent code supplies stable pointer IDs. */
class TouchController(private val sink:GamepadEventSink,
 private var deadZone:Float=0.12f,private var sensitivity:Float=1f,private var rangePixels:Float=180f) {
 private var state=GamepadState()
 private var aimPointer:Int?=null
 @Synchronized fun leftStick(x:Float,y:Float) {
  val (nx,ny)=StickMath.normalize(x,y,deadZone)
  state=state.copy(leftX=nx,leftY=ny); sink.publish(state)
 }
 @Synchronized fun releaseLeftStick() {
  state=state.copy(leftX=0f,leftY=0f); sink.publish(state)
 }
 @Synchronized fun beginAim(pointerId:Int) { aimPointer=pointerId }
 @Synchronized fun moveAim(pointerId:Int,dx:Float,dy:Float) {
  if(aimPointer!=pointerId)return
  val (x,y)=StickMath.swipeDelta(dx,dy,sensitivity,rangePixels)
  state=state.copy(rightX=(state.rightX+x).coerceIn(-1f,1f),
   rightY=(state.rightY+y).coerceIn(-1f,1f)); sink.publish(state)
 }
 @Synchronized fun endAim(pointerId:Int) {
  if(aimPointer!=pointerId)return
  aimPointer=null; state=state.copy(rightX=0f,rightY=0f); sink.publish(state)
 }
 @Synchronized fun setButton(button:Button,pressed:Boolean) {
  val next=state.buttons.toMutableSet()
  if(pressed)next.add(button) else next.remove(button)
  state=state.copy(buttons=next); sink.publish(state)
 }
 @Synchronized fun releaseAll() { aimPointer=null; state=state.released(); sink.publish(state) }
 @Synchronized fun configure(deadZone:Float=this.deadZone,sensitivity:Float=this.sensitivity,
  rangePixels:Float=this.rangePixels) {
  require(deadZone >= 0f && deadZone < 1f && sensitivity>0f && rangePixels>0f)
  this.deadZone=deadZone; this.sensitivity=sensitivity; this.rangePixels=rangePixels
 }
}
