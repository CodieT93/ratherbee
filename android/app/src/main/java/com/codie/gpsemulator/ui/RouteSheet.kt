package com.codie.gpsemulator.ui

import android.content.Context
import android.view.LayoutInflater
import android.widget.Toast
import com.codie.gpsemulator.R
import com.codie.gpsemulator.databinding.SheetRouteBinding
import com.codie.gpsemulator.map.LatLngPoint
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.Locale

class RouteSheet(
    private val context: Context,
    private val currentCenterProvider: () -> LatLngPoint?,
    private val onWaypointsChanged: (List<LatLngPoint>) -> Unit,
    private val onStartRoute: (points: List<LatLngPoint>, speedMps: Float, loop: Boolean, drift: Boolean) -> Unit,
    private val onRequestImportGpx: () -> Unit,
    private val onRequestExportGpx: (gpxXml: String) -> Unit
) {
    private val dialog = BottomSheetDialog(context)
    private val binding = SheetRouteBinding.inflate(LayoutInflater.from(context))
    private val waypoints = mutableListOf<LatLngPoint>()

    val isDriftEnabled: Boolean
        get() = binding.checkDrift.isChecked

    init {
        dialog.setContentView(binding.root)

        binding.btnAddWaypoint.setOnClickListener {
            val pt = currentCenterProvider() ?: return@setOnClickListener
            waypoints.add(pt)
            render()
        }

        binding.btnClearRoute.setOnClickListener {
            waypoints.clear()
            render()
        }

        binding.btnStartRoute.setOnClickListener {
            if (waypoints.size < 2) {
                Toast.makeText(context, "Add at least 2 waypoints", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val speed = when (binding.speedGroup.checkedRadioButtonId) {
                R.id.speedBike -> 5.0f
                R.id.speedDrive -> 13.9f
                else -> 1.4f
            }
            onStartRoute(waypoints.toList(), speed, binding.checkLoop.isChecked, binding.checkDrift.isChecked)
            dialog.dismiss()
        }

        binding.btnImportGpx.setOnClickListener { onRequestImportGpx() }
        binding.btnExportGpx.setOnClickListener {
            if (waypoints.isEmpty()) {
                Toast.makeText(context, "Add waypoints first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onRequestExportGpx(toGpx(waypoints))
        }
    }

    fun show() {
        render()
        dialog.show()
    }

    fun loadGpxXml(xml: String) {
        val regex = Regex("""lat=["']([-0-9.]+)["']\s+lon=["']([-0-9.]+)["']""")
        val parsed = regex.findAll(xml).mapNotNull { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lng = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lng != null) LatLngPoint(lat, lng) else null
        }.toList()
        if (parsed.isEmpty()) {
            Toast.makeText(context, "No waypoints found in GPX", Toast.LENGTH_SHORT).show()
            return
        }
        waypoints.clear()
        waypoints.addAll(parsed)
        render()
        Toast.makeText(context, "Loaded ${parsed.size} GPX waypoints", Toast.LENGTH_SHORT).show()
    }

    private fun render() {
        onWaypointsChanged(waypoints.toList())
        binding.routeSummary.text = if (waypoints.isEmpty()) {
            "0 waypoints — pan map and tap + Waypoint"
        } else {
            "${waypoints.size} waypoints ready (last: %.4f, %.4f)".format(
                Locale.US, waypoints.last().lat, waypoints.last().lng
            )
        }
    }

    private fun toGpx(points: List<LatLngPoint>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="Ratherbee">""")
        appendLine("  <trk><name>Ratherbee Route</name><trkseg>")
        points.forEach { p ->
            appendLine(String.format(Locale.US, """    <trkpt lat="%.6f" lon="%.6f"/>""", p.lat, p.lng))
        }
        appendLine("  </trkseg></trk>")
        appendLine("</gpx>")
    }
}
