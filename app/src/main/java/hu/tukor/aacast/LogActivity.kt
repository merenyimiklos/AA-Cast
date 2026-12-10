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
import hu.tukor.aacast.background.AaDiagnostics

class LogActivity : ComponentActivity() {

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
            addView(button("Másolás") { copyToClipboard() })
            addView(button("Törlés") { clear() })
        }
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
        logText.text = content().ifEmpty { "A napló üres." }
        if (!showsDiagnostics) scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun copyToClipboard() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("AA Cast napló", content()))
        Toast.makeText(this, "Napló a vágólapra másolva", Toast.LENGTH_SHORT).show()
    }

    private fun clear() {
        if (showsDiagnostics) AaDiagnostics.file(this).delete() else EventLog.clear()
        refresh()
    }

    private fun button(title: String, onClick: () -> Unit) = Button(this).apply {
        text = title
        setOnClickListener { onClick() }
    }

    companion object {
        const val EXTRA_DIAGNOSTICS = "diagnostics"
    }
}
