package com.gyropad.core
import kotlin.math.hypot
object StickMath {
 fun normalize(x:Float,y:Float,deadZone:Float=0.12f):Pair<Float,Float> {
  require(deadZone >= 0f && deadZone < 1f)
  val length=hypot(x,y)
  if(length<=deadZone || length==0f) return 0f to 0f
  val magnitude=((length-deadZone)/(1f-deadZone)).coerceIn(0f,1f)
  val scale=magnitude/length
  return (x*scale) to (y*scale)
 }
 /** Direct delta mapping; no acceleration curve. */
 fun swipeDelta(dx:Float,dy:Float,sensitivity:Float,rangePixels:Float):Pair<Float,Float> {
  require(sensitivity>0f && rangePixels>0f)
  return (dx*sensitivity/rangePixels).coerceIn(-1f,1f) to
   (dy*sensitivity/rangePixels).coerceIn(-1f,1f)
 }
}
