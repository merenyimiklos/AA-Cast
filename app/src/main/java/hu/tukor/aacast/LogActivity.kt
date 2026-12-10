package hu.tukor.aacast

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity

/**
 * A hibakereső napló megjelenítése, másolása és törlése. [EXTRA_DIAGNOSTICS] esetén az Android Auto
 * diagnosztikai fájlját mutatja (legfrissebb mentés felül).
 */
class LogActivity : ComponentActivity() {

    private val diagnostics by lazy { intent.getBooleanExtra(EXTRA_DIAGNOSTICS, false) }

    private fun content(): String =
        if (diagnostics) AaDiagnostics.file(this).takeIf { it.exists() }?.readText().orEmpty() else EventLog.text()

    private lateinit var logText: TextView
    private lateinit var scroll: ScrollView
    private val logListener: () -> Unit = { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val copy = Button(this).apply {
            text = "Másolás"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("AA Cast napló", content()))
                Toast.makeText(this@LogActivity, "Napló a vágólapra másolva", Toast.LENGTH_SHORT).show()
            }
        }
        val clear = Button(this).apply {
            text = "Törlés"
            setOnClickListener {
                if (diagnostics) AaDiagnostics.file(this@LogActivity).delete() else EventLog.clear()
                refresh()
            }
        }
        val buttons = LinearLayout(this).apply {
            addView(copy)
            addView(clear)
        }

        logText = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply { addView(logText) }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(24, 24, 24, 24)
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    override fun onStart() {
        super.onStart()
        EventLog.addListener(logListener)
        refresh()
    }

    override fun onStop() {
        EventLog.removeListener(logListener)
        super.onStop()
    }

    companion object {
        const val EXTRA_DIAGNOSTICS = "diagnostics"
    }

    private fun refresh() {
        logText.text = content().ifEmpty { "A napló üres." }
        // A diagnosztikában a legfrissebb mentés van felül, a Naplóban alul.
        if (!diagnostics) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}
