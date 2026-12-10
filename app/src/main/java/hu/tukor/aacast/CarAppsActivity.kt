package hu.tukor.aacast

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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
import hu.tukor.aacast.car.AppPickerScreen
import hu.tukor.aacast.car.DisplayLink
import kotlin.concurrent.thread

/**
 * „Appok az autón”: a telefon összes indítható appja közül itt választható ki, mi jelenjen meg az autós
 * appválasztóban. A választás azonnal mentődik. Az autó vezetés közben csak az első kb. 6 elemet
 * mutatja; a legutóbb használtak mindig elöl vannak.
 */
class CarAppsActivity : ComponentActivity() {

    private class Entry(val pkg: String, val label: String, val icon: Drawable)

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var entries: List<Entry> = emptyList()
    private val selected = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        selected += AppPickerScreen.selected(this)

        search = EditText(this).apply {
            hint = "Keresés"
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = showList()
            })
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(TextView(this).apply { text = "Appok betöltése…" })

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad, pad, 0)
            addView(TextView(this@CarAppsActivity).apply {
                text = "Appok az autón"
                textSize = 24f
            })
            addView(TextView(this@CarAppsActivity).apply {
                text = "A bejelölt appok jelennek meg az autós appválasztóban. Vezetés közben az autó csak " +
                    "az első kb. 6 elemet mutatja; a legutóbb használtak mindig elöl vannak. A DRM-védett " +
                    "appok (pl. Netflix) és a banki appok az autón fekete képet adnak."
                setPadding(0, pad / 2, 0, pad / 2)
            })
            addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ScrollView(this@CarAppsActivity).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })

        // Sok app ikonjának betöltése eltarthat egy ideig: háttérszálon.
        thread {
            val loaded = loadApps()
            runOnUiThread {
                entries = loaded
                showList()
            }
        }
    }

    /** Az indítható appok (és a Samsung Videólejátszó, aminek nem mindig van ikonja az indítóban). */
    private fun loadApps(): List<Entry> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toMutableSet()
        packages += AppPickerScreen.CANDIDATES.filter { AppPickerScreen.installed(pm, it) != null }
        packages -= packageName
        return packages.mapNotNull { pkg ->
            val info: ApplicationInfo = AppPickerScreen.installed(pm, pkg) ?: return@mapNotNull null
            Entry(pkg, label(pm, info), pm.getApplicationIcon(info))
        }.sortedBy { it.label.lowercase() }
    }

    private fun label(pm: PackageManager, info: ApplicationInfo): String {
        val name = pm.getApplicationLabel(info).toString()
        return if (info.packageName == DisplayLink.MAPS) "$name (a videó mellett, bal oldalon)" else name
    }

    /** A lista: elöl a kiválasztottak, a keresés szerint szűrve. */
    private fun showList() {
        if (entries.isEmpty()) return
        val query = search.text.toString().trim().lowercase()
        val shown = entries.filter { query.isEmpty() || it.label.lowercase().contains(query) }
            .sortedBy { it.pkg !in selected }
        list.removeAllViews()
        val iconPx = (40 * resources.displayMetrics.density).toInt()
        val rowPad = (8 * resources.displayMetrics.density).toInt()
        shown.forEach { entry ->
            val check = CheckBox(this).apply {
                isChecked = entry.pkg in selected
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected += entry.pkg else selected -= entry.pkg
                    Prefs.setCarApps(this@CarAppsActivity, selected)
                }
            }
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, rowPad, 0, rowPad)
                isClickable = true
                setOnClickListener { check.toggle() }
                addView(ImageView(this@CarAppsActivity).apply { setImageDrawable(entry.icon) }, LinearLayout.LayoutParams(iconPx, iconPx))
                addView(LinearLayout(this@CarAppsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(rowPad * 2, 0, 0, 0)
                    addView(TextView(this@CarAppsActivity).apply {
                        text = entry.label
                        textSize = 17f
                    })
                    AppPickerScreen.drmNote(entry.pkg)?.let { note ->
                        addView(TextView(this@CarAppsActivity).apply {
                            text = note
                            textSize = 13f
                        })
                    }
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(check)
            })
        }
    }
}
