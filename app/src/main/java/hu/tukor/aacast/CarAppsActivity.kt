package hu.tukor.aacast

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import hu.tukor.aacast.car.CarApps
import kotlin.concurrent.thread

class CarAppsActivity : ComponentActivity() {

    private class Entry(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var search: EditText
    private lateinit var loading: TextView
    private val adapter = AppAdapter()
    private val dragHelper = ItemTouchHelper(DragCallback())

    private var entries: Map<String, Entry> = emptyMap()
    private var shown: MutableList<Entry> = mutableListOf()
    private val selected = mutableSetOf<String>()
    private val order = mutableListOf<String>()

    private val searching: Boolean get() = search.text.isNotBlank()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = dp(20)
        selected += CarApps.selected(this)
        search = EditText(this).apply {
            hint = "Keresés"
            isSingleLine = true
            doAfterTextChanged { showList() }
        }
        loading = TextView(this).apply { text = "Appok betöltése…" }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@CarAppsActivity)
            adapter = this@CarAppsActivity.adapter
        }
        dragHelper.attachToRecyclerView(list)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(padding, padding, padding, 0)
            addView(TextView(this@CarAppsActivity).apply {
                text = "Appok az autón"
                textSize = 24f
            })
            addView(TextView(this@CarAppsActivity).apply {
                text = HELP
                setPadding(0, padding / 2, 0, padding / 2)
            })
            addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(loading)
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        thread {
            val loaded = loadApps()
            val savedOrder = CarApps.selectedInOrder(this).filter { it in loaded }
            runOnUiThread {
                entries = loaded
                order += savedOrder
                loading.isVisible = false
                showList()
            }
        }
    }

    private fun loadApps(): Map<String, Entry> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toMutableSet()
        packages += CarApps.VIDEO_APPS.filter { CarApps.info(pm, it) != null }
        packages -= packageName
        return packages.mapNotNull { pkg ->
            val info = CarApps.info(pm, pkg) ?: return@mapNotNull null
            Entry(pkg, displayLabel(pkg, pm.getApplicationLabel(info).toString()), pm.getApplicationIcon(info))
        }.associateBy { it.pkg }
    }

    private fun displayLabel(pkg: String, name: String) =
        if (pkg == CarApps.MAPS) "$name (a videó mellett, bal oldalon)" else name

    private fun showList() {
        if (entries.isEmpty()) return
        val query = search.text.toString().trim().lowercase()
        val checked = order.mapNotNull(entries::get)
        val unchecked = entries.values.filter { it.pkg !in order }.sortedBy { it.label.lowercase() }
        shown = (checked + unchecked).filter { query.isEmpty() || it.label.lowercase().contains(query) }.toMutableList()
        adapter.notifyDataSetChanged()
    }

    private fun setChecked(entry: Entry, checked: Boolean) {
        if (checked) {
            selected += entry.pkg
            if (entry.pkg !in order) order += entry.pkg
        } else {
            selected -= entry.pkg
            order -= entry.pkg
        }
        save()
        showList()
    }

    private fun save() {
        Prefs.setCarApps(this, selected)
        Prefs.setCarAppOrder(this, order)
    }

    private fun canDrag(position: Int) = !searching && position in order.indices

    private fun createRow(): RowHolder {
        val rowPadding = dp(8)
        val iconPx = dp(40)
        val icon = ImageView(this)
        val label = TextView(this).apply { textSize = 17f }
        val note = TextView(this).apply { textSize = 13f }
        val check = CheckBox(this)
        val handle = TextView(this).apply {
            text = "≡"
            textSize = 28f
            gravity = Gravity.CENTER
            setPadding(rowPadding * 2, 0, rowPadding, 0)
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rowPadding * 2, 0, 0, 0)
            addView(label)
            addView(note)
        }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, rowPadding, 0, rowPadding)
            isClickable = true
            layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))
            addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(check)
            addView(handle, LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        return RowHolder(row, icon, label, note, check, handle)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class RowHolder(
        private val row: LinearLayout,
        private val icon: ImageView,
        private val label: TextView,
        private val note: TextView,
        private val check: CheckBox,
        private val handle: TextView,
    ) : RecyclerView.ViewHolder(row) {

        init {
            handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) dragHelper.startDrag(this)
                true
            }
            row.setOnClickListener { check.toggle() }
        }

        fun bind(entry: Entry, draggable: Boolean) {
            icon.setImageDrawable(entry.icon)
            label.text = entry.label
            val drmNote = CarApps.drmNote(entry.pkg)
            note.text = drmNote
            note.isVisible = drmNote != null
            check.setOnCheckedChangeListener(null)
            check.isChecked = entry.pkg in selected
            check.setOnCheckedChangeListener { _, checked -> setChecked(entry, checked) }
            handle.visibility = if (draggable) View.VISIBLE else View.INVISIBLE
        }
    }

    private inner class AppAdapter : RecyclerView.Adapter<RowHolder>() {
        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = createRow()

        override fun onBindViewHolder(holder: RowHolder, position: Int) = holder.bind(shown[position], canDrag(position))
    }

    private inner class DragCallback : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {

        override fun isLongPressDragEnabled() = false

        override fun getDragDirs(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder) =
            if (canDrag(holder.bindingAdapterPosition)) super.getDragDirs(recyclerView, holder) else 0

        override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            canDrag(target.bindingAdapterPosition)

        override fun onMove(recyclerView: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val fromPosition = from.bindingAdapterPosition
            val toPosition = to.bindingAdapterPosition
            shown.add(toPosition, shown.removeAt(fromPosition))
            order.add(toPosition, order.removeAt(fromPosition))
            adapter.notifyItemMoved(fromPosition, toPosition)
            return true
        }

        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, holder)
            save()
        }
    }

    private companion object {
        const val HELP = "A bejelölt appok jelennek meg az autós appválasztóban, ebben a sorrendben. Átrendezéshez " +
            "húzd őket a ≡ jelnél fogva; a legutóbb használt app mindig az első. A DRM-védett appok (pl. Netflix) " +
            "és a banki appok az autón fekete képet adnak."
    }
}
