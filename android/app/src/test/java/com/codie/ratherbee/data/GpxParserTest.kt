package com.codie.ratherbee.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxParserTest {

    @Test
    fun `parses trkpt with lon before lat and extra attributes`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><trkseg>
                <trkpt lon="115.8605" ele="12.3" lat="-31.9505"/>
                <trkpt lat="-31.9510" lon="115.8610"><ele>15</ele></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val pts = GpxParser.parse(xml)
        assertEquals(2, pts.size)
        assertEquals(-31.9505, pts[0].lat, 1e-6)
        assertEquals(115.8605, pts[0].lng, 1e-6)
        assertEquals(-31.9510, pts[1].lat, 1e-6)
        assertEquals(115.8610, pts[1].lng, 1e-6)
    }

    @Test
    fun `falls back to wpt when no trkpt present and rejects invalid coords`() {
        val xml = """
            <gpx version="1.1">
              <wpt lat="95.0" lon="10.0"/>
              <wpt lat="35.6762" lon="139.6503"/>
            </gpx>
        """.trimIndent()

        val pts = GpxParser.parse(xml)
        assertEquals(1, pts.size)
        assertEquals(35.6762, pts[0].lat, 1e-6)
        assertEquals(139.6503, pts[0].lng, 1e-6)
    }

    @Test
    fun `returns empty list for blank or malformed xml`() {
        assertTrue(GpxParser.parse("").isEmpty())
        assertTrue(GpxParser.parse("<not-xml").isEmpty())
    }
}
