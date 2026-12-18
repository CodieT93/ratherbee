package com.codie.ratherbee.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.codie.ratherbee.R
import com.codie.ratherbee.data.GpxParser
import com.codie.ratherbee.databinding.ItemWaypointBinding
import com.codie.ratherbee.databinding.SheetRouteBinding
import com.codie.ratherbee.map.LatLngPoint
import com.codie.ratherbee.service.RouteStepper
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import java.util.Collections
import java.util.Locale
import kotlin.math.roundToInt

class RouteSheet(
    private val context: Context,
    private val currentCenterProvider: () -> LatLngPoint?,
    private val onWaypointsChanged: (List<LatLngPoint>) -> Unit,
    private val onStartRoute: (points: List<LatLngPoint>, speedMps: Float, loop: Boolean, drift: Boolean) -> Boolean,
    private val onRequestImportGpx: () -> Unit,
    private val onRequestExportGpx: (gpxXml: String) -> Unit
) {
    private val dialog = BottomSheetDialog(context)
    private val binding = SheetRouteBinding.inflate(LayoutInflater.from(context))
    private val draftPrefs = context.getSharedPreferences("ratherbee_route_draft", Context.MODE_PRIVATE)
    private val waypoints = loadDraftWaypoints()
    private val adapter = WaypointAdapter()

    val isDriftEnabled: Boolean
        get() = binding.checkDrift.isChecked

    init {
        dialog.setContentView(binding.root)

        binding.waypointsRecycler.layoutManager = LinearLayoutManager(context)
        binding.waypointsRecycler.adapter = adapter

        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0
        ) {
            override fun onMove(
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = vh.adapterPosition
                val to = target.adapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                Collections.swap(waypoints, from, to)
                adapter.notifyItemMoved(from, to)
                return true
            }

            override fun clearView(rv: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(rv, viewHolder)
                render()
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
        }).attachToRecyclerView(binding.waypointsRecycler)

        binding.speedGroup.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) renderSummary()
        }

        binding.btnAddWaypoint.setOnClickListener {
            val pt = currentCenterProvider() ?: return@setOnClickListener
            waypoints.add(pt)
            render()
            dialog.behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        }

        binding.btnClearRoute.setOnClickListener {
            if (waypoints.isEmpty()) return@setOnClickListener
            val backup = waypoints.toList()
            waypoints.clear()
            render()
            Snackbar.make(binding.root, "Cleared ${backup.size} waypoints", Snackbar.LENGTH_LONG)
                .setAction("Undo") {
                    waypoints.clear()
                    waypoints.addAll(backup)
                    render()
                }
                .show()
        }

        binding.btnStartRoute.setOnClickListener {
            if (waypoints.size < 2) return@setOnClickListener
            if (onStartRoute(waypoints.toList(), selectedSpeedMps(), binding.checkLoop.isChecked, binding.checkDrift.isChecked)) {
                dialog.dismiss()
            }
        }

        binding.btnImportGpx.setOnClickListener { onRequestImportGpx() }
        binding.btnExportGpx.setOnClickListener {
            if (waypoints.isEmpty()) {
                Snackbar.make(binding.root, "Add waypoints first", Snackbar.LENGTH_SHORT).show()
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
        val parsed = GpxParser.parse(xml)
        if (parsed.isEmpty()) {
            Snackbar.make(binding.root, "No waypoints found in GPX", Snackbar.LENGTH_SHORT).show()
            return
        }
        waypoints.clear()
        waypoints.addAll(parsed)
        render()
        Snackbar.make(binding.root, "Loaded ${parsed.size} GPX waypoints", Snackbar.LENGTH_SHORT).show()
    }

    private fun selectedSpeedMps(): Float = when (binding.speedGroup.checkedButtonId) {
        R.id.speedBike -> 5.0f
        R.id.speedDrive -> 13.9f
        else -> 1.4f
    }

    private fun render() {
        onWaypointsChanged(waypoints.toList())
        val hasWaypoints = waypoints.isNotEmpty()
        binding.waypointsHeader.visibility = if (hasWaypoints) View.VISIBLE else View.GONE
        binding.waypointsRecycler.visibility = if (hasWaypoints) View.VISIBLE else View.GONE
        saveDraftWaypoints()
        adapter.notifyDataSetChanged()

        val canPlay = waypoints.size >= 2
        binding.btnStartRoute.isEnabled = canPlay
        binding.btnStartRoute.alpha = if (canPlay) 1f else 0.45f
        binding.btnClearRoute.isEnabled = hasWaypoints
        binding.btnClearRoute.alpha = if (hasWaypoints) 1f else 0.4f

        renderSummary()
    }

    private fun renderSummary() {
        if (waypoints.isEmpty()) {
            binding.routeSummary.text = "0 waypoints — pan map and tap + Waypoint"
            return
        }
        if (waypoints.size == 1) {
            binding.routeSummary.text = "1 waypoint — add 1 more to play"
            return
        }
        var meters = 0.0
        for (i in 0 until waypoints.lastIndex) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            meters += RouteStepper.haversineMeters(a.lat, a.lng, b.lat, b.lng)
        }
        val distText = if (meters >= 1000.0) {
            String.format(Locale.US, "%.1f km", meters / 1000.0)
        } else {
            "${meters.roundToInt()} m"
        }
        val mins = ((meters / selectedSpeedMps()) / 60.0).roundToInt().coerceAtLeast(1)
        val mode = when (binding.speedGroup.checkedButtonId) {
            R.id.speedBike -> "bike"
            R.id.speedDrive -> "drive"
            else -> "walk"
        }
        binding.routeSummary.text = "${waypoints.size} waypoints · $distText · ~$mins min $mode"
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

    private inner class WaypointAdapter : RecyclerView.Adapter<WaypointAdapter.VH>() {
        inner class VH(val itemBinding: ItemWaypointBinding) : RecyclerView.ViewHolder(itemBinding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val itemBinding = ItemWaypointBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(itemBinding)
        }

        override fun getItemCount(): Int = waypoints.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val pt = waypoints[position]
            holder.itemBinding.waypointNumber.text = (position + 1).toString()
            holder.itemBinding.waypointCoords.text = String.format(Locale.US, "%.5f, %.5f", pt.lat, pt.lng)
            holder.itemBinding.btnRemoveWaypoint.setOnClickListener {
                val idx = holder.adapterPosition
                if (idx != RecyclerView.NO_POSITION) {
                    waypoints.removeAt(idx)
                    render()
                }
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(
                holder.itemBinding.root,
                "Move up"
            ) { _, _ ->
                val idx = holder.adapterPosition
                if (idx > 0) {
                    Collections.swap(waypoints, idx, idx - 1)
                    render()
                    true
                } else {
                    false
                }
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(
                holder.itemBinding.root,
                "Move down"
            ) { _, _ ->
                val idx = holder.adapterPosition
                if (idx != RecyclerView.NO_POSITION && idx < waypoints.lastIndex) {
                    Collections.swap(waypoints, idx, idx + 1)
                    render()
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun loadDraftWaypoints(): MutableList<LatLngPoint> {
        val raw = draftPrefs.getString("draft", null) ?: return mutableListOf()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            MutableList(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                LatLngPoint(obj.getDouble("lat"), obj.getDouble("lng"))
            }
        }.getOrDefault(mutableListOf())
    }

    private fun saveDraftWaypoints() {
        val arr = org.json.JSONArray()
        waypoints.forEach { p ->
            arr.put(org.json.JSONObject().put("lat", p.lat).put("lng", p.lng))
        }
        draftPrefs.edit().putString("draft", arr.toString()).apply()
    }
}
