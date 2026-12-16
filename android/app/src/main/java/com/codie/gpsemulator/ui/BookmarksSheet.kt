package com.codie.gpsemulator.ui

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.codie.gpsemulator.R
import com.codie.gpsemulator.data.BookmarkStore
import com.codie.gpsemulator.data.SavedPlace
import com.codie.gpsemulator.databinding.SheetBookmarksBinding
import com.codie.gpsemulator.map.LatLngPoint
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

class BookmarksSheet(
    private val context: Context,
    private val store: BookmarkStore,
    private val currentCenterProvider: () -> LatLngPoint?,
    private val onSelect: (SavedPlace) -> Unit
) {
    private val dialog = BottomSheetDialog(context)
    private val binding = SheetBookmarksBinding.inflate(LayoutInflater.from(context))

    init {
        dialog.setContentView(binding.root)
        binding.btnSaveCurrent.setOnClickListener { promptSaveCurrent() }
    }

    fun show() {
        render()
        dialog.show()
    }

    private fun promptSaveCurrent() {
        val center = currentCenterProvider() ?: return
        val input = EditText(context).apply {
            hint = "Location name (e.g. Office)"
            setText("%.4f, %.4f".format(center.lat, center.lng))
            selectAll()
        }
        AlertDialog.Builder(context)
            .setTitle("Save Location")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val label = input.text?.toString()?.trim().orEmpty()
                    .ifEmpty { "%.4f, %.4f".format(center.lat, center.lng) }
                store.add(label, center.lat, center.lng)
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun render() {
        val items = store.list()
        binding.bookmarksList.removeAllViews()
        binding.emptyBookmarks.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE

        items.forEach { place ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 12, 0, 12)
            }
            val text = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = "${place.name}\n%.5f, %.5f".format(place.lat, place.lng)
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                textSize = 14f
                setOnClickListener {
                    onSelect(place)
                    dialog.dismiss()
                }
            }
            val del = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                this.text = "Delete"
                setTextColor(ContextCompat.getColor(context, R.color.red_stop))
                setOnClickListener {
                    store.delete(place.id)
                    render()
                }
            }
            row.addView(text)
            row.addView(del)
            binding.bookmarksList.addView(row)
        }
    }
}
