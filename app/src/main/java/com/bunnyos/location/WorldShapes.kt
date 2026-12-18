package com.bunnyos.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The world for a toy globe: a few hundred hand-simplified coastline points (longitude, latitude
 * pairs) rounded off into chubby outlines on the unit sphere at start-up. No map tiles, no
 * network, no asset.
 */
object WorldShapes {
    /** The ice round the south pole, which is not green. */
    val ice: List<List<Outline>> by lazy { listOf(listOf(Outline.rounded(ANTARCTICA))) }

    /** Each landmass: its coast first, then any inland seas cut out of it. */
    val lands: List<List<Outline>> by lazy {
        LAND.map { p ->
            buildList {
                add(Outline.rounded(p))
                if (p === EURASIA) { add(Outline.rounded(BLACK_SEA)); add(Outline.rounded(CASPIAN)) }
                if (p === AMERICAS) add(Outline.rounded(HUDSON_BAY))
            }
        }
    }

    private val BLACK_SEA = floatArrayOf(
        28f, 41.2f, 28f, 43f, 29.5f, 45f, 31f, 46.5f, 33f, 46f, 33.5f, 44.6f, 36f, 45.2f, 38f, 47f, 41.5f, 42.5f, 41.5f, 41.5f,
        36f, 41.7f, 31.5f, 41.2f, 29f, 41f,
    )
    private val CASPIAN = floatArrayOf(
        47f, 45f, 51f, 47f, 53f, 45f, 51f, 43f, 53f, 41f, 54f, 37f, 51f, 36.7f, 49f, 38f, 49f, 40f, 47.5f, 43f,
    )
    private val HUDSON_BAY = floatArrayOf(
        -94.5f, 59f, -92f, 57f, -88f, 56.5f, -82.5f, 55.2f, -80.5f, 52f, -79f, 51.5f, -78.7f, 55f, -77.5f, 59.5f, -78f, 62.3f,
        -83f, 64f, -88f, 64f, -90f, 63.5f, -94f, 61f,
    )
    private val EURASIA = floatArrayOf(
        -9.5f, 37f, -9f, 43f, -1.8f, 43.4f, -1.2f, 46f, -4.7f, 48.4f, 1.5f, 50.5f, 4f, 52f, 8.5f, 54f, 8.5f, 57f, 10.5f, 57.7f,
        10.5f, 55.5f, 12f, 54.3f, 14f, 54f, 19f, 54.4f, 21f, 57f, 24f, 57.3f, 24f, 59.4f, 30f, 60f, 23f, 60f, 21.5f, 61f,
        21.5f, 64f, 25f, 65.5f, 22f, 65.8f, 17.5f, 62.5f, 18.5f, 60f, 16.5f, 57f, 14f, 55.5f, 12.7f, 56f, 11f, 59f, 8f, 58f,
        5f, 59f, 5f, 62f, 10f, 64.5f, 14f, 67.5f, 19f, 70f, 26f, 71f, 30f, 70f, 40f, 67.5f, 33f, 66.5f, 41f, 66f, 44f, 68f,
        54f, 68.5f, 60f, 69f, 68f, 69f, 66f, 71f, 73f, 72.5f, 80f, 73f, 88f, 75f, 100f, 77.5f, 105f, 77.5f, 113f, 74f,
        127f, 73f, 140f, 72.5f, 150f, 71.5f, 160f, 70f, 170f, 70f, 180f, 69f, 190f, 66f, 180f, 65f, 172f, 64f, 178f, 62.5f, 170f, 60f,
        163f, 59.5f, 162f, 56f, 156.5f, 51f, 155.8f, 57f, 150f, 59.5f, 143f, 59f, 137f, 54f, 141f, 52.5f, 140f, 48f,
        135f, 43.5f, 131f, 42.5f, 129.5f, 41f, 127.5f, 39.5f, 129.5f, 36.5f, 129f, 35f, 126.5f, 34.5f, 126f, 37f, 125f, 39.5f,
        121.5f, 39f, 121f, 40.5f, 118f, 39f, 119f, 37.3f, 122.5f, 37f, 120f, 35f, 121.5f, 32f, 122f, 30f, 120f, 27f,
        117f, 23.5f, 114f, 22.3f, 110.5f, 21f, 108f, 21.5f, 106f, 19f, 109f, 15f, 109f, 11.5f, 105f, 8.7f, 105f, 10f,
        103f, 10.5f, 100.5f, 13.5f, 99.5f, 10f, 100.5f, 7f, 103.5f, 4f, 103.5f, 1.3f, 101f, 3f, 98.5f, 8f, 98f, 14f,
        97.5f, 17f, 94.5f, 16f, 94f, 19f, 91.5f, 22.5f, 89f, 21.8f, 86.5f, 20f, 84f, 18f, 80.2f, 15f, 80f, 10f, 77.5f, 8.2f,
        76f, 10.5f, 73f, 17f, 72.8f, 21f, 70f, 21f, 68.5f, 23.5f, 66.5f, 25.3f, 62f, 25.2f, 57f, 25.8f, 56.3f, 26.3f,
        56.5f, 24.5f, 59.8f, 22.5f, 58.5f, 20.5f, 55f, 17f, 52f, 16f, 45f, 12.8f, 43.3f, 12.7f, 42.8f, 15f, 41f, 19f,
        39f, 22f, 37f, 25f, 35f, 28f, 34.8f, 29.5f, 34f, 31.3f, 35f, 33f, 36f, 36f, 32f, 36.2f, 29f, 36.5f, 27f, 37f,
        26.3f, 39.3f, 26.2f, 40.5f, 24f, 40.8f, 23f, 39.8f, 24f, 38f, 22.5f, 36.5f, 21.5f, 37f, 21f, 39f, 19.5f, 41f,
        19f, 42f, 15.5f, 45f, 13.5f, 45.5f, 12.3f, 45.3f, 12.5f, 44f, 14f, 42f, 16f, 41.5f, 18.5f, 40f, 17f, 39f,
        16.5f, 38f, 15.7f, 38f, 16f, 39.5f, 15.5f, 40f, 12.5f, 41.5f, 10.5f, 43f, 8.8f, 44.4f, 7f, 43.6f, 4f, 43.4f,
        3f, 42f, 3.2f, 41.8f, 0.8f, 41f, -0.3f, 39.5f, 0f, 38.5f, -1f, 37.5f, -2.2f, 36.7f, -4.5f, 36.7f, -5.6f, 36f,
        -6.3f, 36.7f, -7.4f, 37.2f,
    )
    private val AFRICA = floatArrayOf(
        -17.2f, 14.7f, -16.5f, 12f, -13.5f, 9.5f, -11f, 7f, -8f, 4.5f, -4f, 5.2f, 0f, 5.5f, 3f, 6.3f, 6f, 4.3f, 8.5f, 4.5f,
        9.5f, 3f, 9.5f, 0f, 12f, -5f, 13.5f, -11f, 12f, -17f, 14.5f, -23f, 15.5f, -27f, 18f, -32.5f, 19.5f, -34.8f,
        22f, -34f, 26f, -33.7f, 29f, -32f, 32.5f, -28.5f, 32.8f, -26f, 35.5f, -24f, 35f, -20f, 40.5f, -15f, 40.5f, -10.5f,
        39f, -6f, 41f, -2f, 44f, 1f, 48f, 5f, 51f, 10.5f, 51f, 12f, 44f, 10.5f, 43f, 11.8f, 43.3f, 12.7f, 41f, 14.5f,
        38.5f, 18f, 37f, 21f, 35f, 24f, 34f, 27f, 32.6f, 29.9f, 32.3f, 31.2f, 29f, 30.9f, 25f, 31.7f, 20f, 32f,
        19f, 30.3f, 15f, 32.2f, 11f, 33f, 10.5f, 34.5f, 10f, 37f, 8f, 36.9f, 5f, 36.8f, 0f, 35.8f, -2f, 35.1f,
        -5.5f, 35.8f, -6.5f, 34f, -9.5f, 31f, -10f, 29f, -13f, 27.5f, -15.5f, 24.5f, -17f, 21f,
    )
    private val AMERICAS = floatArrayOf(
        -166f, 68.5f, -156f, 71.3f, -141f, 69.7f, -128f, 70f, -115f, 68.5f, -100f, 68f, -90f, 69f, -82f, 68f, -76f, 64f,
        -70f, 61f, -65f, 60f, -62f, 57f, -56f, 53f, -60f, 50f, -66f, 50f, -70f, 47f, -65f, 46f, -61f, 45.5f, -66f, 44f,
        -70f, 43.5f, -70.5f, 42f, -74f, 40.5f, -76f, 37f, -76f, 35f, -81f, 31.5f, -80f, 27f, -80.5f, 25.2f, -82f, 26.5f,
        -82.7f, 29f, -84f, 30f, -88f, 30.3f, -90f, 29.2f, -94f, 29.5f, -97f, 27f, -97.5f, 23f, -97.5f, 21f, -96f, 19f,
        -94.5f, 18.2f, -91f, 18.5f, -90.5f, 21f, -87f, 21.5f, -87.5f, 18f, -88f, 16f, -84f, 15.8f, -83.3f, 12f,
        -83.7f, 10.5f, -82f, 9f, -79f, 9.5f, -77.5f, 8.5f,
        // ...on into South America and back up its west coast
        -75.5f, 10.8f, -72f, 12f, -71f, 11f, -68f, 10.5f, -64f, 10.6f, -61f, 10.5f, -60f, 8.5f, -57f, 6f, -52.5f, 5f,
        -50f, 1.5f, -50f, 0f, -48f, -1f, -44f, -2.5f, -40f, -3f, -35f, -5.2f, -35f, -8.5f, -37.5f, -12f, -39f, -15f,
        -39.8f, -19.5f, -41.5f, -22.5f, -45f, -23.5f, -48.5f, -26f, -49f, -29f, -52f, -32f, -54f, -34.5f, -57f, -35f, -57f, -38f,
        -62f, -39f, -65f, -41f, -63.5f, -42.5f, -65.5f, -45f, -67.5f, -46.5f, -66f, -48f, -69f, -51f, -68.5f, -52.5f, -71f, -54f,
        -74f, -52f, -75.5f, -47f, -73.8f, -43f, -73.5f, -37f, -71.5f, -32f, -71.5f, -28f, -70.3f, -23f, -70.2f, -18.5f, -76f, -14f,
        -78.5f, -10f, -81f, -6f, -81f, -4.5f, -80f, -2f, -80.2f, 0.5f, -79f, 2f, -77.5f, 4f, -77.5f, 6.5f,
        -80f, 7.2f, -83f, 8.2f, -86f, 11f, -87.5f, 13f, -91.5f, 14f,
        -94f, 16f, -96f, 15.7f, -101f, 17.5f, -105.5f, 20f, -105.5f, 23f, -109f, 25.5f, -112.8f, 31f, -114.7f, 31.7f,
        -117f, 32.5f, -118.5f, 34f, -121f, 35f, -122.5f, 37.5f, -124f, 40.5f, -124.2f, 43f, -124f, 46.5f, -123f, 48.3f,
        -125f, 50f, -128f, 52f, -130f, 55f, -134f, 58f, -139f, 59.8f, -144f, 60f, -148f, 60.2f, -152f, 59f, -154f, 57.5f,
        -158f, 56.5f, -162f, 55f, -164.5f, 54.5f, -160f, 58.5f, -162f, 60f, -165f, 62f, -161f, 64.5f, -166f, 65f,
        -168f, 65.7f, -163f, 67f,
    )
    private val AUSTRALIA = floatArrayOf(
        113.5f, -22f, 114f, -26f, 115f, -30f, 115f, -34f, 118f, -35f, 123f, -34f, 126f, -32.3f, 131f, -31.5f, 134f, -32.5f,
        135.5f, -35f, 138f, -35.5f, 140f, -38f, 143.5f, -38.8f, 146.3f, -39f, 150f, -37.5f, 151f, -33.5f, 153f, -30f,
        153.2f, -26f, 150.5f, -22.5f, 146f, -19f, 145.3f, -15f, 143.5f, -14f, 142.5f, -10.7f, 141.5f, -13f, 141.5f, -17f,
        139.5f, -17.5f, 136.5f, -15.7f, 136f, -12f, 132.5f, -11.3f, 130f, -12.5f, 129.5f, -15f, 125f, -14.5f, 123f, -17f,
        121f, -19.5f, 116f, -20.7f,
    )
    private val GREENLAND = floatArrayOf(
        -73f, 78f, -60f, 82f, -30f, 83.5f, -20f, 81.5f, -18f, 77f, -21f, 72f, -22f, 70.5f, -27f, 68f, -34f, 66f, -40f, 65f,
        -42f, 60f, -44f, 60f, -49f, 62.5f, -53f, 66.5f, -55f, 70f, -58f, 75f, -67f, 76f,
    )
    private val ANTARCTICA = floatArrayOf(
        -160f, -78f, -130f, -74f, -100f, -74f, -75f, -73f, -65f, -68f, -60f, -64f, -58f, -64.5f,
        -62f, -70f, -60f, -76f, -45f, -78f, -30f, -76f, -15f, -72f, 0f, -70f, 20f, -70f, 40f, -68f, 60f, -67f, 70f, -68f,
        75f, -70f, 90f, -66f, 110f, -66.5f, 130f, -66f, 150f, -68f, 165f, -71f, 170f, -77f, 180f, -78f,
    )

    private val LAND: List<FloatArray> = listOf(
        EURASIA, AFRICA, AMERICAS, AUSTRALIA, GREENLAND,
        // islands
        floatArrayOf(-24f, 65.5f, -22f, 66.4f, -16f, 66.5f, -13.6f, 65f, -18f, 63.4f, -22f, 63.8f),
        floatArrayOf(-5.5f, 50f, 1.5f, 51f, 1.7f, 52.8f, -0.3f, 54.5f, -2f, 56f, -2f, 57.6f, -4f, 58.6f, -6f, 58.3f, -5.5f, 56.5f, -5f, 55f, -3f, 54f, -4.5f, 53f, -4.5f, 52f, -5.2f, 51.6f, -3.3f, 51.4f),
        floatArrayOf(-10f, 52f, -6f, 52.2f, -6f, 54.2f, -8f, 55.3f, -10f, 54f),
        floatArrayOf(-85f, 22f, -82f, 23f, -77f, 21.5f, -74f, 20f, -77.5f, 19.9f, -81f, 22f),
        floatArrayOf(-74.4f, 18.5f, -72f, 19.9f, -68.5f, 18.6f, -71f, 17.8f),
        floatArrayOf(-65f, 62.7f, -62f, 66.5f, -68f, 70f, -78f, 72.5f, -90f, 73.5f, -85f, 70f, -81f, 69f, -74f, 65f, -69f, 62.9f),
        floatArrayOf(-118f, 70f, -105f, 73f, -100f, 71f, -105f, 68.5f, -115f, 68.5f),
        floatArrayOf(-90f, 77f, -78f, 76f, -70f, 79f, -62f, 82f, -80f, 83f, -92f, 81f),
        floatArrayOf(51.5f, 71.5f, 55f, 73.5f, 60f, 76f, 68f, 77f, 63f, 75f, 58f, 72f, 55f, 70.5f),
        floatArrayOf(44f, -25f, 47f, -25f, 49f, -21f, 50.4f, -15.5f, 49.5f, -12f, 47.5f, -14.5f, 44f, -17f, 43.5f, -22f),
        floatArrayOf(144.7f, -40.7f, 148.3f, -40.9f, 148f, -43.2f, 146f, -43.6f),
        floatArrayOf(172.7f, -34.5f, 175f, -37f, 178.5f, -37.7f, 176f, -41.5f, 174.8f, -41.2f, 174.5f, -39f, 173f, -35.5f),
        floatArrayOf(172.7f, -40.5f, 174f, -41.5f, 172.7f, -43.8f, 171f, -44.5f, 168f, -46.5f, 166.5f, -46f, 170f, -43f, 171.5f, -41.5f),
        // Japan
        floatArrayOf(130.8f, 33.9f, 132f, 34.5f, 135f, 35.6f, 136.5f, 37f, 138.5f, 37.5f, 140f, 39.8f, 140f, 41.5f, 141.5f, 41f, 142f, 39.5f, 141f, 38f, 140.8f, 36f, 140.8f, 35.2f, 139.8f, 34.9f, 138.8f, 34.6f, 137f, 34.6f, 136f, 33.5f, 135f, 33.5f, 135.2f, 34.5f, 133f, 34.2f, 131f, 33.9f),
        floatArrayOf(140f, 42f, 141f, 45.4f, 145.4f, 44.2f, 143.2f, 42f, 141.5f, 42.5f),
        floatArrayOf(129.8f, 33f, 131.8f, 33.3f, 131.5f, 31.2f, 130.5f, 31f, 129.8f, 32.5f),
        floatArrayOf(132.5f, 33.6f, 134.5f, 34.2f, 134.3f, 33.3f, 133f, 32.8f),
        floatArrayOf(142f, 46f, 143f, 49f, 143f, 54f, 142f, 53.5f, 142f, 49.5f),
        floatArrayOf(120.2f, 23f, 121.5f, 25.2f, 122f, 24.5f, 120.8f, 22f),
        floatArrayOf(108.7f, 19.2f, 110.5f, 20.1f, 111f, 19.5f, 109f, 18.2f),
        // South-east Asia
        floatArrayOf(120f, 18.5f, 122.3f, 18.5f, 122.4f, 16f, 122.6f, 13.6f, 120.6f, 13.6f, 119.8f, 16f),
        floatArrayOf(122f, 7f, 125f, 9.5f, 126.5f, 7f, 126f, 6f, 124f, 6f, 123f, 7.5f),
        floatArrayOf(122f, 10.5f, 125f, 11f, 125.5f, 10f, 123.5f, 9.5f),
        floatArrayOf(109f, 1.5f, 111f, 2.5f, 113f, 3.2f, 115f, 5f, 117f, 7f, 119f, 5f, 118f, 2.5f, 117.5f, 1f, 116.5f, -3f, 114f, -4f, 111f, -3f, 110f, -1.5f),
        floatArrayOf(95.3f, 5.6f, 98f, 4f, 100.5f, 2f, 104f, -1f, 106f, -3f, 105.8f, -5.8f, 104f, -5f, 102f, -4f, 100f, -1.5f, 98.5f, 1.8f, 97f, 3.3f),
        floatArrayOf(105.2f, -6.8f, 108f, -6.5f, 112f, -6.8f, 114.5f, -7.8f, 114.5f, -8.7f, 110f, -8.2f, 106.5f, -7.4f),
        floatArrayOf(119f, -5f, 120.5f, -5.5f, 121.5f, -4f, 123f, -4f, 121.5f, -1f, 125f, 1.5f, 120f, 0.8f, 119.7f, -1.2f, 118.8f, -3f),
        floatArrayOf(131f, -1f, 135f, -3.3f, 138f, -1.6f, 144f, -3.7f, 147.5f, -6f, 150f, -10.5f, 147f, -10f, 143.5f, -8.5f, 141f, -9.2f, 138f, -8.3f, 137.5f, -5.5f, 133.5f, -4f, 132f, -2.8f),
        floatArrayOf(79.8f, 9.8f, 81.8f, 7.5f, 81f, 6f, 80f, 6.2f, 79.8f, 8f),
        // Mediterranean islands
        floatArrayOf(12.5f, 38f, 15.5f, 38.2f, 15f, 36.7f),
        floatArrayOf(8.2f, 41f, 9.7f, 41f, 9.5f, 39f, 8.5f, 39f),
    )
}

/**
 * A closed outline on the unit sphere, its points running anticlockwise seen from outside.
 * [project] flattens it for a [Globe] without allocating.
 */
class Outline private constructor(private val p: FloatArray) {
    val points get() = p.size / 3

    /**
     * Writes the outline as the viewer sees it into [out] as x, y pairs (unit disc, y up) and
     * returns how many points, or 0 when it is wholly on the far side. Points round the back are
     * pushed out to [RIM], just past the edge of the disc, so the shape is cut off by the horizon.
     *
     * A shape that surrounds the point exactly behind the globe comes out inside out (its back runs
     * round the rim the long way); [Trace.inverted] then says to fill everything the outline does
     * not enclose.
     */
    fun project(globe: Globe, out: Trace): Int {
        out.count = 0
        out.inverted = false
        var seen = false
        val n = points
        // start from the last point, so the first step already knows what came before it
        var prevHidden = false
        var prevAngle = 0f
        for (k in -1 until n) {
            val i = (if (k < 0) n - 1 else k) * 3
            globe.rotate(p[i], p[i + 1], p[i + 2])
            val hidden = globe.z < 0f
            if (!hidden) {
                if (k >= 0) { seen = true; out.add(globe.x, globe.y) }
            } else {
                val a = atan2(globe.y, globe.x)
                if (k >= 0) {
                    if (prevHidden) {
                        // walk round the rim instead of cutting across the disc
                        var d = a - prevAngle
                        if (d > PI) d -= TAU else if (d < -PI) d += TAU
                        val steps = (abs(d) / RIM_STEP).toInt()
                        for (s in 1..steps) {
                            val b = prevAngle + d * s / (steps + 1)
                            out.add(cos(b) * RIM, sin(b) * RIM)
                        }
                    }
                    out.add(cos(a) * RIM, sin(a) * RIM)
                }
                prevAngle = a
            }
            prevHidden = hidden
        }
        // anticlockwise shapes enclose positive area; the inside-out ones come out short by a whole disc
        out.inverted = out.area() < -0.2f * PI.toFloat()
        if (!seen && !out.inverted) out.count = 0
        return out.count
    }

    companion object {
        /** Where hidden points go: far enough out that a step along the rim never shows inside the disc. */
        const val RIM = 1.1f
        private const val RIM_STEP = 0.35f
        private const val TAU = (2 * PI).toFloat()
        /** Spacing of the points along a coast, in radians. */
        private const val SPACING = 0.026f
        /** How far corners are rounded off, in radians; small islands get less so they survive. */
        private const val ROUNDING = 0.034f

        /** Longitude, latitude pairs in degrees, evenly spaced along the sphere and smoothed. */
        fun rounded(lonLat: FloatArray): Outline {
            val n = lonLat.size / 2
            val v = FloatArray(n * 3)
            for (i in 0 until n) Globe.unit(lonLat[i * 2 + 1].toDouble(), lonLat[i * 2].toDouble(), v, i * 3)

            // walk the outline at an even pace
            val dist = FloatArray(n + 1)
            for (i in 0 until n) {
                val a = i * 3
                val b = (i + 1) % n * 3
                dist[i + 1] = dist[i] + sqrt(sq(v[b] - v[a]) + sq(v[b + 1] - v[a + 1]) + sq(v[b + 2] - v[a + 2]))
            }
            val length = dist[n]
            val spacing = min(SPACING, length / 16f)
            val m = (length / spacing).toInt()
            val even = FloatArray(m * 3)
            var seg = 0
            for (j in 0 until m) {
                val d = length * j / m
                while (seg < n - 1 && dist[seg + 1] < d) seg++
                val f = if (dist[seg + 1] > dist[seg]) (d - dist[seg]) / (dist[seg + 1] - dist[seg]) else 0f
                val a = seg * 3
                val b = (seg + 1) % n * 3
                for (c in 0..2) even[j * 3 + c] = v[a + c] + (v[b + c] - v[a + c]) * f
            }

            // round the corners off
            val sigma = min(ROUNDING, length * 0.05f) / spacing
            val reach = (sigma * 2.5f).toInt().coerceAtLeast(1)
            val smooth = FloatArray(m * 3)
            for (j in 0 until m) {
                var x = 0f; var y = 0f; var z = 0f
                for (d in -reach..reach) {
                    val w = exp(-0.5f * sq(d / sigma))
                    val i = (j + d).mod(m) * 3
                    x += even[i] * w; y += even[i + 1] * w; z += even[i + 2] * w
                }
                val l = sqrt(x * x + y * y + z * z)
                smooth[j * 3] = x / l; smooth[j * 3 + 1] = y / l; smooth[j * 3 + 2] = z / l
            }
            return Outline(if (clockwise(smooth)) reversed(smooth) else smooth)
        }

        private fun clockwise(p: FloatArray): Boolean {
            val n = p.size / 3
            var cx = 0f; var cy = 0f; var cz = 0f
            for (i in 0 until n) { cx += p[i * 3]; cy += p[i * 3 + 1]; cz += p[i * 3 + 2] }
            var turn = 0f
            for (i in 0 until n) {
                val a = i * 3
                val b = (i + 1) % n * 3
                turn += cx * (p[a + 1] * p[b + 2] - p[a + 2] * p[b + 1]) +
                    cy * (p[a + 2] * p[b] - p[a] * p[b + 2]) +
                    cz * (p[a] * p[b + 1] - p[a + 1] * p[b])
            }
            return turn < 0f
        }

        private fun reversed(p: FloatArray): FloatArray {
            val n = p.size / 3
            return FloatArray(p.size) { p[(n - 1 - it / 3) * 3 + it % 3] }
        }

        private fun sq(x: Float) = x * x
    }
}

/** A reusable buffer of projected points. */
class Trace {
    var xy = FloatArray(1024)
        private set
    var count = 0
    var inverted = false

    fun add(x: Float, y: Float) {
        if (count * 2 + 2 > xy.size) xy = xy.copyOf(xy.size * 2)
        xy[count * 2] = x
        xy[count * 2 + 1] = y
        count++
    }

    /** Signed area, positive when the points run anticlockwise (y up). */
    fun area(): Float {
        var s = 0f
        var j = count - 1
        for (i in 0 until count) {
            s += xy[j * 2] * xy[i * 2 + 1] - xy[i * 2] * xy[j * 2 + 1]
            j = i
        }
        return s / 2f
    }
}

/**
 * The camera on the globe: an orthographic view with one place facing the viewer. [look] aims it,
 * then [place] or [rotate] leave a point's position in [x] (right), [y] (up) and [z] (towards the
 * viewer; negative is round the back), all in globe radii.
 */
class Globe {
    var x = 0f; private set
    var y = 0f; private set
    var z = 0f; private set
    private var sinLon = 0f
    private var cosLon = 1f
    private var sinLat = 0f
    private var cosLat = 1f
    private val v = FloatArray(3)

    fun look(lat: Float, lon: Float) {
        sinLat = sin(lat * RAD); cosLat = cos(lat * RAD)
        sinLon = sin(lon * RAD); cosLon = cos(lon * RAD)
    }

    fun place(lat: Double, lon: Double) {
        unit(lat, lon, v, 0)
        rotate(v[0], v[1], v[2])
    }

    /** A point on the unit sphere: x towards 0N 0E, y towards 0N 90E, z towards the north pole. */
    fun rotate(px: Float, py: Float, pz: Float) {
        val forward = px * cosLon + py * sinLon
        x = py * cosLon - px * sinLon
        y = pz * cosLat - forward * sinLat
        z = pz * sinLat + forward * cosLat
    }

    companion object {
        private const val RAD = (PI / 180).toFloat()

        fun unit(lat: Double, lon: Double, out: FloatArray, at: Int) {
            val phi = Math.toRadians(lat)
            val lam = Math.toRadians(lon)
            out[at] = (cos(phi) * cos(lam)).toFloat()
            out[at + 1] = (cos(phi) * sin(lam)).toFloat()
            out[at + 2] = sin(phi).toFloat()
        }
    }
}
