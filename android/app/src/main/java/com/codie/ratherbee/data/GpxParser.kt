package com.codie.ratherbee.data

import com.codie.ratherbee.map.LatLngPoint
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

object GpxParser {
    const val MAX_WAYPOINTS = 5_000

    fun parse(xml: String): List<LatLngPoint> {
        if (xml.isBlank()) return emptyList()
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isExpandEntityReferences = false
                runCatching { isXIncludeAware = false }
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val tags = listOf("trkpt", "rtept", "wpt")
            for (tag in tags) {
                val nodes = doc.getElementsByTagName(tag)
                if (nodes.length > 0) {
                    return@runCatching buildList {
                        val count = minOf(nodes.length, MAX_WAYPOINTS)
                        for (i in 0 until count) {
                            val attrs = nodes.item(i).attributes ?: continue
                            val lat = attrs.getNamedItem("lat")?.nodeValue?.toDoubleOrNull()
                            val lng = attrs.getNamedItem("lon")?.nodeValue?.toDoubleOrNull()
                            if (lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
                                lat in -90.0..90.0 && lng in -180.0..180.0
                            ) {
                                add(LatLngPoint(lat, lng))
                            }
                        }
                    }
                }
            }
            emptyList()
        }.getOrDefault(emptyList())
    }
}
