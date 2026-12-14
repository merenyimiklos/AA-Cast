package hu.tukor.aacast

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import hu.tukor.aacast.background.AaDiagnostics

class LogActivity : ComponentActivity() {

    private val views by lazy { PhoneViews(this) }
    private val showsDiagnostics by lazy { intent.getBooleanExtra(EXTRA_DIAGNOSTICS, false) }
    private lateinit var logText: TextView
    private lateinit var scroll: ScrollView
    private val logListener: () -> Unit = { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logText = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply { addView(logText) }
        val buttons = LinearLayout(this).apply {
            addView(views.button(getString(R.string.log_copy)) { copyToClipboard() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(views.button(getString(R.string.log_clear)) { clear() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginStart = views.padding / 2
            })
        }
        setContentView(views.page(views.column {
            addView(views.title(getString(if (showsDiagnostics) R.string.diagnostics_title else R.string.log_title)))
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }))
    }

    override fun onStart() {
        super.onStart()
        EventLog.onChanged.add(logListener)
        refresh()
    }

    override fun onStop() {
        EventLog.onChanged.remove(logListener)
        super.onStop()
    }

    private fun content(): String = if (showsDiagnostics) {
        AaDiagnostics.file(this).takeIf { it.exists() }?.readText().orEmpty()
    } else {
        EventLog.text()
    }

    private fun refresh() {
        logText.text = content().ifEmpty { getString(R.string.log_empty) }
        if (!showsDiagnostics) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun copyToClipboard() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("AA Cast log", content()))
        Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
    }

    private fun clear() {
        if (showsDiagnostics) AaDiagnostics.file(this).delete() else EventLog.clear()
        refresh()
    }

    companion object {
        const val EXTRA_DIAGNOSTICS = "diagnostics"
    }
}
