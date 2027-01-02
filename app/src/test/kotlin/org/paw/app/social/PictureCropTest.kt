package org.paw.app.social

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureCropTest {
    private fun near(a: Float, b: Float, eps: Float = 1e-4f, what: String = "") {
        assertTrue("$what $a is not close to $b", abs(a - b) <= eps)
    }

    private fun oddTurn(turn: Int) = (((turn % 4) + 4) % 4) % 2 == 1

    private fun pointAt(view: CropView, turn: Int): Pair<Float, Float> {
        val x = view.cx - view.rw / 2f
        val y = view.cy - view.rh / 2f
        return when (turn) {
            1 -> y to -x
            2 -> -x to -y
            3 -> -y to x
            else -> x to y
        }
    }

    private fun map(view: CropView, sourceWidth: Float, sourceHeight: Float, u: Float, v: Float, outWidth: Float): Pair<Float, Float> {
        val ux = u - sourceWidth / 2f
        val uy = v - sourceHeight / 2f
        val (rx, ry) = when (view.turn) {
            1 -> -uy to ux
            2 -> -ux to -uy
            3 -> uy to -ux
            else -> ux to uy
        }
        val k = outWidth / view.sw
        return k * (view.rw / 2f + rx - view.x) to k * (view.rh / 2f + ry - view.y)
    }

    @Test
    fun aCropCoversItsFrameFromTheMiddleWithNoEmptyEdge() {
        val frame = 512f to 512f
        val banner = 1500f to 560f
        val cases = listOf(
            Triple(1200f to 800f, frame, listOf(0, 1, 2, 3)),
            Triple(300f to 2000f, banner, listOf(0, 1, 2, 3)),
            Triple(1500f to 560f, banner, listOf(0)),
            Triple(512f to 512f, frame, listOf(0)),
        )
        for ((source, target, turns) in cases) for (turn in turns) for (zoom in listOf(1f, 1.3f, 2f, MAX_PICTURE_ZOOM)) {
            val state = settleCrop(CropState(zoom = zoom, turn = turn), source.first, source.second, target.first, target.second)
            val v = cropView(state, source.first, source.second, target.first, target.second)
            val (rw, rh) = if (oddTurn(turn)) source.second to source.first else source.first to source.second
            near(v.rw, rw, what = "width")
            near(v.rh, rh, what = "height")
            val base = minOf(rw / target.first, rh / target.second)
            near(v.sw, target.first * base / v.zoom, what = "sample width")
            near(v.sh, target.second * base / v.zoom, what = "sample height")
            assertTrue("starts inside the picture", v.x >= -1e-4f && v.y >= -1e-4f)
            assertTrue("ends inside the picture", v.x + v.sw <= rw + 1e-4f && v.y + v.sh <= rh + 1e-4f)
            near(v.sw / v.sh, target.first / target.second, what = "shape")
        }
    }

    @Test
    fun draggingCannotLeaveAnEmptyEdgeAtAnyZoomOrTurn() {
        val source = 1400f to 700f
        val frame = 1500f to 560f
        for (turn in 0 until 4) for (zoom in listOf(1f, 2f, MAX_PICTURE_ZOOM)) {
            var state = settleCrop(CropState(zoom = zoom, turn = turn), source.first, source.second, frame.first, frame.second)
            for ((dx, dy) in listOf(5000f to 5000f, -5000f to -5000f, 100f to -300f)) {
                state = moveCrop(state, dx, dy, 500f, 200f, source.first, source.second, frame.first, frame.second)
                val v = cropView(state, source.first, source.second, frame.first, frame.second)
                val (rw, rh) = if (oddTurn(turn)) source.second to source.first else source.first to source.second
                assertTrue("x inside", v.x >= -1e-4f && v.x + v.sw <= rw + 1e-4f)
                assertTrue("y inside", v.y >= -1e-4f && v.y + v.sh <= rh + 1e-4f)
            }
        }
    }

    @Test
    fun zoomingKeepsThePointUnderTheFingersAndClampsTheZoom() {
        val source = 1000f to 1000f
        val frame = 512f to 512f
        val before = cropView(CropState(), source.first, source.second, frame.first, frame.second)
        val afterState = zoomCrop(CropState(), 2f, 0.3f, 0.7f, source.first, source.second, frame.first, frame.second)
        val after = cropView(afterState, source.first, source.second, frame.first, frame.second)
        near(after.x + 0.3f * after.sw, before.x + 0.3f * before.sw, what = "x anchor")
        near(after.y + 0.7f * after.sh, before.y + 0.7f * before.sh, what = "y anchor")
        assertEquals(MAX_PICTURE_ZOOM, cropView(zoomCrop(CropState(), 99f, 0.5f, 0.5f, source.first, source.second, frame.first, frame.second), source.first, source.second, frame.first, frame.second).zoom, 1e-6f)
        assertEquals(1f, cropView(zoomCrop(CropState(), 0.1f, 0.5f, 0.5f, source.first, source.second, frame.first, frame.second), source.first, source.second, frame.first, frame.second).zoom, 1e-6f)
    }

    @Test
    fun aPinchAndDragKeepsItsPointUnderTheMovedMidpoint() {
        val source = 1000f to 1000f
        val frame = 512f to 512f
        val before = cropView(CropState(), source.first, source.second, frame.first, frame.second)
        val state = gestureCrop(CropState(), 0.4f, 0.6f, 0.55f, 0.45f, 1.5f, source.first, source.second, frame.first, frame.second)
        val after = cropView(state, source.first, source.second, frame.first, frame.second)
        near(after.x + 0.55f * after.sw, before.x + 0.4f * before.sw, what = "x point")
        near(after.y + 0.45f * after.sh, before.y + 0.6f * before.sh, what = "y point")
        assertTrue(abs(after.zoom - 1.5f) < 1e-5f)
    }

    @Test
    fun turningKeepsTheSubjectInTheMiddleAndFourTurnsReturn() {
        val source = 1200f to 800f
        val frame = 512f to 512f
        val start = settleCrop(zoomCrop(CropState(), 2f, 0.5f, 0.5f, source.first, source.second, frame.first, frame.second), source.first, source.second, frame.first, frame.second)
        var state = start
        val before = cropView(start, source.first, source.second, frame.first, frame.second)
        val (ox, oy) = pointAt(before, 0)
        repeat(4) {
            state = rotateCrop(state, 1, source.first, source.second, frame.first, frame.second)
            val now = cropView(state, source.first, source.second, frame.first, frame.second)
            val (x, y) = pointAt(now, now.turn)
            near(x, ox, 1e-3f, "x subject")
            near(y, oy, 1e-3f, "y subject")
        }
        assertEquals(0, state.turn)
        val end = cropView(state, source.first, source.second, frame.first, frame.second)
        near(end.x, before.x, 1e-3f)
        near(end.y, before.y, 1e-3f)
        near(end.zoom, before.zoom)
        assertEquals(3, rotateCrop(state, -1, source.first, source.second, frame.first, frame.second).turn)
    }

    @Test
    fun rotationMapsTheWholePictureIntoTheFrameClockwise() {
        val source = 1200f to 800f
        val frame = 512f to 512f
        for (turn in listOf(0, 1, 2, 3)) {
            val state = settleCrop(CropState(turn = turn), source.first, source.second, frame.first, frame.second)
            val v = cropView(state, source.first, source.second, frame.first, frame.second)
            val corners = listOf(0f to 0f, source.first to 0f, 0f to source.second, source.first to source.second)
                .map { map(v, source.first, source.second, it.first, it.second, frame.first) }
            val xs = corners.map { it.first }
            val ys = corners.map { it.second }
            assertTrue("covers width", xs.min() <= 1e-3f && xs.max() >= frame.first - 1e-3f)
            assertTrue("covers height", ys.min() <= 1e-3f && ys.max() >= frame.second - 1e-3f)
            assertTrue("wide enough", xs.max() - xs.min() >= frame.first - 1e-2f)
            assertTrue("tall enough", ys.max() - ys.min() >= frame.second - 1e-2f)
            val centre = map(v, source.first, source.second, source.first / 2f, source.second / 2f, frame.first)
            near(centre.first, frame.first / 2f, what = "centre x")
            near(centre.second, frame.second / 2f, what = "centre y")
        }
    }

    @Test
    fun anUntouchedPictureIsRecognisedAfterTurnsThatAddUpToNone() {
        val source = 1200f to 800f
        val frame = 512f to 512f
        assertTrue(cropUnchanged(CropState(), source.first, source.second, frame.first, frame.second))
        assertFalse(cropUnchanged(rotateCrop(CropState(), 1, source.first, source.second, frame.first, frame.second), source.first, source.second, frame.first, frame.second))
        val back = rotateCrop(rotateCrop(CropState(), 1, source.first, source.second, frame.first, frame.second), -1, source.first, source.second, frame.first, frame.second)
        assertTrue(cropUnchanged(back, source.first, source.second, frame.first, frame.second))
        assertFalse(cropUnchanged(CropState(zoom = 2f), source.first, source.second, frame.first, frame.second))
        assertFalse(cropUnchanged(moveCrop(CropState(), 50f, 0f, 300f, 300f, source.first, source.second, frame.first, frame.second), source.first, source.second, frame.first, frame.second))
    }

    @Test
    fun transientZeroPreviewDimensionsPreserveTheCropExactly() {
        val start = CropState(2.5f, 0.62f, 0.41f, 3)
        for ((w, h) in listOf(0f to 320f, 320f to 0f, 0f to 0f, Float.NaN to 320f, 320f to Float.POSITIVE_INFINITY)) {
            assertEquals(start, previewGestureCrop(start, 100f, 80f, 12f, -10f, 1.2f, w, h, 1200f, 800f, 1080f, 1080f))
        }
        val resumed = previewGestureCrop(start, 100f, 80f, 12f, -10f, 1.2f, 320f, 320f, 1200f, 800f, 1080f, 1080f)
        assertEquals(3f, resumed.zoom, 1e-6f)
        assertEquals(start.turn, resumed.turn)
    }

    @Test
    fun invalidGeometryDoesNotSettleAgainstAPlaceholder() {
        val state = CropState(2f, 0.6f, 0.4f, 1)
        for (invalid in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            for (dims in listOf(
                listOf(invalid, 800f, 512f, 512f), listOf(1200f, invalid, 512f, 512f),
                listOf(1200f, 800f, invalid, 512f), listOf(1200f, 800f, 512f, invalid),
            )) {
                val (sw, sh, fw, fh) = dims
                assertEquals(state, settleCrop(state, sw, sh, fw, fh))
                assertEquals(state, gestureCrop(state, 0.2f, 0.3f, 0.4f, 0.5f, 2f, sw, sh, fw, fh))
                assertEquals(state, rotateCrop(state, 1, sw, sh, fw, fh))
                val view = cropView(state, sw, sh, fw, fh)
                assertTrue(listOf(view.sw, view.sh, view.x, view.y, view.cx, view.cy).all { it.isFinite() })
            }
        }
    }

    @Test
    fun malformedGestureSamplesAreIgnoredRatherThanPoisoningTheNextGesture() {
        val state = CropState(2f, 0.6f, 0.4f, 1)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            for (i in 0..4) {
                val args = mutableListOf(0.2f, 0.3f, 0.4f, 0.5f, 1.3f)
                args[i] = bad
                assertEquals(state, gestureCrop(state, args[0], args[1], args[2], args[3], args[4], 1200f, 800f, 512f, 512f))
            }
            assertEquals(state, previewGestureCrop(state, 100f, 80f, bad, 0f, 1f, 320f, 320f, 1200f, 800f, 512f, 512f))
            assertEquals(state, zoomCrop(state, bad, 0.5f, 0.5f, 1200f, 800f, 512f, 512f))
            assertEquals(state, moveCrop(state, 1f, bad, 320f, 320f, 1200f, 800f, 512f, 512f))
        }
        for (bad in listOf(0f, -1f)) {
            assertEquals(state, gestureCrop(state, 0.2f, 0.3f, 0.4f, 0.5f, bad, 1200f, 800f, 512f, 512f))
        }
        assertEquals(state, previewGestureCrop(state, Float.MAX_VALUE, 80f, Float.MAX_VALUE, 0f, 1f, 320f, 320f, 1200f, 800f, 512f, 512f))
        assertEquals(CropState(), settleCrop(CropState(Float.NaN, Float.NaN, Float.POSITIVE_INFINITY), 512f, 512f, 512f, 512f))
        assertEquals(3f, gestureCrop(state, 0.5f, 0.5f, 0.5f, 0.5f, 1.5f, 1200f, 800f, 512f, 512f).zoom, 1e-6f)
    }

    @Test
    fun minimumZoomNeverInvertsThePanRangeForAnyPictureFrame() {
        // 552/1080 * 1080 rounds above 552 by exactly 6.1035156E-5 in float arithmetic.
        val sources = listOf(552f to 552f, 752f to 752f, 1f to 2400f, 2400f to 1f, 1023f to 1024f, 2399f to 2400f, 613f to 917f)
        val frames = listOf(512f to 512f, 1080f to 1080f, 1500f to 560f)
        for ((sw, sh) in sources) for ((fw, fh) in frames) for (turn in 0..3) {
            var state = CropState(1f, 1f, 0f, turn)
            for (factor in listOf(0.01f, 1f, 1.0000001f, Float.MAX_VALUE, 0.01f)) {
                state = gestureCrop(state, 0f, 1f, 1f, 0f, factor, sw, sh, fw, fh)
                val v = cropView(state, sw, sh, fw, fh)
                assertTrue(v.zoom in 1f..MAX_PICTURE_ZOOM)
                assertTrue(v.sw > 0f && v.sh > 0f && v.sw <= v.rw && v.sh <= v.rh)
                assertTrue(v.x in 0f..maxOf(0f, v.rw - v.sw))
                assertTrue(v.y in 0f..maxOf(0f, v.rh - v.sh))
                assertTrue(state.x.isFinite() && state.y.isFinite())
            }
            assertEquals(1f, state.zoom, 0f)
            val rotated = rotateCrop(state, 1, sw, sh, fw, fh)
            assertEquals((turn + 1) % 4, rotated.turn)
            val after = cropView(rotated, sw, sh, fw, fh)
            assertTrue(after.sw <= after.rw && after.sh <= after.rh)
        }
    }
}
