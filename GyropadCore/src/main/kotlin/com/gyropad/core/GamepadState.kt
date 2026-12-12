package com.gyropad.core
data class GamepadState(
 val leftX:Float=0f,val leftY:Float=0f,val rightX:Float=0f,val rightY:Float=0f,
 val leftTrigger:Float=0f,val rightTrigger:Float=0f,val buttons:Set<Button> = emptySet(),
 val dpadX:Int=0,val dpadY:Int=0
) {
 init {
  require(leftX in -1f..1f && leftY in -1f..1f)
  require(rightX in -1f..1f && rightY in -1f..1f)
  require(leftTrigger in 0f..1f && rightTrigger in 0f..1f)
  require(dpadX in -1..1 && dpadY in -1..1)
 }
 fun released()=GamepadState()
}
enum class Button { A,B,X,Y,LB,RB,LEFT_STICK,RIGHT_STICK,START,BACK,GUIDE }
interface GamepadEventSink { fun publish(state:GamepadState); fun close() }
