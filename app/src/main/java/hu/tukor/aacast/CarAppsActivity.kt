package hu.tukor.aacast

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.widget.doAfterTextChanged
import hu.tukor.aacast.car.CarApps
import kotlin.concurrent.thread

class CarAppsActivity : ComponentActivity() {

    private class Entry(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var entries: List<Entry> = emptyList()
    private val selected = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = dp(20)
        selected += CarApps.selected(this)
        search = EditText(this).apply {
            hint = "Keresés"
            isSingleLine = true
            doAfterTextChanged { showList() }
        }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@CarAppsActivity).apply { text = "Appok betöltése…" })
        }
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
            addView(ScrollView(this@CarAppsActivity).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        thread {
            val loaded = loadApps()
            runOnUiThread {
                entries = loaded
                showList()
            }
        }
    }

    private fun loadApps(): List<Entry> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toMutableSet()
        packages += CarApps.VIDEO_APPS.filter { CarApps.info(pm, it) != null }
        packages -= packageName
        return packages.mapNotNull { pkg ->
            val info = CarApps.info(pm, pkg) ?: return@mapNotNull null
            Entry(pkg, displayLabel(pkg, pm.getApplicationLabel(info).toString()), pm.getApplicationIcon(info))
        }.sortedBy { it.label.lowercase() }
    }

    private fun displayLabel(pkg: String, name: String) =
        if (pkg == CarApps.MAPS) "$name (a videó mellett, bal oldalon)" else name

    private fun showList() {
        if (entries.isEmpty()) return
        val query = search.text.toString().trim().lowercase()
        val shown = entries.filter { query.isEmpty() || it.label.lowercase().contains(query) }.sortedBy { it.pkg !in selected }
        list.removeAllViews()
        shown.forEach { list.addView(row(it)) }
    }

    private fun row(entry: Entry): LinearLayout {
        val rowPadding = dp(8)
        val iconPx = dp(40)
        val check = CheckBox(this).apply {
            isChecked = entry.pkg in selected
            setOnCheckedChangeListener { _, checked ->
                if (checked) selected += entry.pkg else selected -= entry.pkg
                Prefs.setCarApps(this@CarAppsActivity, selected)
            }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rowPadding * 2, 0, 0, 0)
            addView(TextView(this@CarAppsActivity).apply {
                text = entry.label
                textSize = 17f
            })
            CarApps.drmNote(entry.pkg)?.let { note ->
                addView(TextView(this@CarAppsActivity).apply {
                    text = note
                    textSize = 13f
                })
            }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, rowPadding, 0, rowPadding)
            isClickable = true
            setOnClickListener { check.toggle() }
            addView(ImageView(this@CarAppsActivity).apply { setImageDrawable(entry.icon) }, LinearLayout.LayoutParams(iconPx, iconPx))
            addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(check)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val HELP = "A bejelölt appok jelennek meg az autós appválasztóban. Vezetés közben az autó csak " +
            "az első kb. 6 elemet mutatja; a legutóbb használtak mindig elöl vannak. A DRM-védett " +
            "appok (pl. Netflix) és a banki appok az autón fekete képet adnak."
    }
}
