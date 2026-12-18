package com.codie.ratherbee.ui

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.codie.ratherbee.data.BookmarkStore
import com.codie.ratherbee.data.SavedPlace
import com.codie.ratherbee.databinding.ItemBookmarkBinding
import com.codie.ratherbee.databinding.SheetBookmarksBinding
import com.codie.ratherbee.map.LatLngPoint
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import java.util.Locale

class BookmarksSheet(
    private val context: Context,
    private val store: BookmarkStore,
    private val currentCenterProvider: () -> LatLngPoint?,
    private val onSelect: (SavedPlace) -> Unit,
    private val onRequestSearch: () -> Unit = {},
    private val onRequestPasteCoords: () -> Unit = {}
) {
    private val dialog = BottomSheetDialog(context)
    private val binding = SheetBookmarksBinding.inflate(LayoutInflater.from(context))
    private var items: List<SavedPlace> = emptyList()
    private val adapter = BookmarkAdapter()

    init {
        dialog.setContentView(binding.root)
        binding.bookmarksRecycler.layoutManager = LinearLayoutManager(context)
        binding.bookmarksRecycler.adapter = adapter
        binding.btnSaveCurrent.setOnClickListener { promptSaveCurrent() }
        binding.btnEmptySearch.setOnClickListener {
            dialog.dismiss()
            onRequestSearch()
        }
        binding.btnEmptyPaste.setOnClickListener {
            dialog.dismiss()
            onRequestPasteCoords()
        }
    }

    fun show() {
        render()
        dialog.show()
    }

    private fun promptSaveCurrent() {
        val center = currentCenterProvider() ?: return
        val density = context.resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padV = (8 * density).toInt()
        val input = EditText(context).apply {
            hint = "Location name (e.g. Office)"
            contentDescription = "Location name"
            maxLines = 1
            isSingleLine = true
            setText(String.format(Locale.US, "%.4f, %.4f", center.lat, center.lng))
            selectAll()
        }
        val container = android.widget.FrameLayout(context).apply {
            setPadding(padH, padV, padH, 0)
            addView(input)
        }
        val dlg = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setTitle("Save Location")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val label = input.text?.toString()?.trim().orEmpty()
                    .ifEmpty { String.format(Locale.US, "%.4f, %.4f", center.lat, center.lng) }
                store.add(label, center.lat, center.lng)
                render()
            }
            .setNegativeButton("Cancel", null)
            .create()
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
        input.requestFocus()
    }

    private fun render() {
        items = store.list()
        val empty = items.isEmpty()
        binding.emptyBookmarks.visibility = if (empty) View.VISIBLE else View.GONE
        binding.bookmarksRecycler.visibility = if (empty) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
    }

    private inner class BookmarkAdapter : RecyclerView.Adapter<BookmarkAdapter.VH>() {
        inner class VH(val itemBinding: ItemBookmarkBinding) : RecyclerView.ViewHolder(itemBinding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val itemBinding = ItemBookmarkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(itemBinding)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val place = items[position]
            holder.itemBinding.bookmarkName.text = place.name
            holder.itemBinding.bookmarkCoords.text = String.format(Locale.US, "%.5f, %.5f", place.lat, place.lng)
            holder.itemBinding.root.setOnClickListener {
                onSelect(place)
                dialog.dismiss()
            }
            holder.itemBinding.btnDeleteBookmark.setOnClickListener {
                val idx = holder.adapterPosition
                if (idx == RecyclerView.NO_POSITION) return@setOnClickListener
                store.delete(place.id)
                render()
                Snackbar.make(binding.root, "Deleted ${place.name}", Snackbar.LENGTH_LONG)
                    .setAction("Undo") {
                        store.restore(place, idx)
                        render()
                    }
                    .show()
            }
        }
    }
}
