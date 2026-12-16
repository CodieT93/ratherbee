package com.codie.ratherbee.data

import com.codie.ratherbee.map.LatLngPoint
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

object GpxParser {
    fun parse(xml: String): List<LatLngPoint> {
        if (xml.isBlank()) return emptyList()
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val tags = listOf("trkpt", "rtept", "wpt")
            for (tag in tags) {
                val nodes = doc.getElementsByTagName(tag)
                if (nodes.length > 0) {
                    return@runCatching buildList {
                        for (i in 0 until nodes.length) {
                            val attrs = nodes.item(i).attributes ?: continue
                            val lat = attrs.getNamedItem("lat")?.nodeValue?.toDoubleOrNull()
                            val lng = attrs.getNamedItem("lon")?.nodeValue?.toDoubleOrNull()
                            if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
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
