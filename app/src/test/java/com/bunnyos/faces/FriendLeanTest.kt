package com.bunnyos.faces

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captain: "the friend holding that banner watch face, when u move the watch, the friend should move also". Runs the
 * Friend face's lean, slide and the sign's lag, as watchface.xml has them, on a watch tipped, shaken and held still.
 */
class FriendLeanTest {
    private val xml = File("../watchface/src/main/res/raw/watchface.xml").readText()

    @Test fun `the Friend leans and slides with the watch, the sign swings behind, and the time stays upright enough to read`() {
        val scene = FaceFile.read(xml.byteInputStream(), FaceChoice.FRIEND.mode, 0).scene
        fun FaceNode.transform(target: String) = children.single { it.tag == "Transform" && it["target"] == target }
        val friend = scene.all().single { it["name"] == "friend_lean" }
        val still = scene.all().single { it["name"] == "sign_still" }
        val sign = scene.all().single { it["name"] == "sign_lag" }
        val now = HashMap<String, Double>()
        val felt = FeltMovement(0f, 6f, 7.75f)
        var nanos = 0L
        var steepest = 0f
        fun run(seconds: Double, ax: Float, ay: Float, az: Float): Triple<Float, Float, Float> {
            var at = Triple(0f, 0f, 0f)
            repeat(kotlin.math.round(seconds * 30).toInt()) {
                nanos += 33_333_333L
                now["SECOND"] = (nanos / 1_000_000_000L % 60).toDouble()
                now["MILLISECOND"] = (nanos / 1_000_000L % 1000).toDouble()
                felt.take(ax, ay, az, nanos)?.let { now["ACCELEROMETER_X"] = it[0].toDouble(); now["ACCELEROMETER_Y"] = it[1].toDouble(); now["ACCELEROMETER_Z"] = it[2].toDouble() }
                val lean = friend.transform("angle").wanted(now, nanos)
                at = Triple(lean, friend.transform("x").wanted(now, nanos), lean + still.transform("angle").wanted(now, nanos) + sign.transform("angle").wanted(now, nanos))
                steepest = maxOf(steepest, abs(at.third))
            }
            return at
        }
        now["ACCELEROMETER_X"] = 0.0; now["ACCELEROMETER_Y"] = 6.0; now["ACCELEROMETER_Z"] = 7.75

        val held = run(3.0, 0f, 6f, 7.75f)
        assertTrue("upright on a wrist held up: $held", abs(held.first) < 1f && abs(held.second) < 2f)
        // the left side of the watch down: the Friend leans and slides to the left, the sign a little less, later
        val first = run(0.2, 3f, 6f, 7f)
        val tipped = run(3.0, 3f, 6f, 7f)
        assertTrue("leans left: $tipped", tipped.first < -4f && tipped.second < -10f)
        assertTrue("the sign follows less far: $tipped", tipped.third < 0f && abs(tipped.third) < abs(tipped.first))
        assertTrue("and behind: at first $first", abs(first.third) < abs(tipped.third))
        // shaken, it wobbles
        val wobble = (0 until 30).map { k -> run(0.05, if (k % 2 == 0) 13f else -13f, 8f, 6f).first }
        assertTrue("wobbles: $wobble", wobble.max() - wobble.min() > 6f)
        assertTrue("the time stays readable: the sign never tips past $steepest degrees", steepest < 22f)
    }
}
