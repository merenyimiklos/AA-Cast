package hu.tukor.aacast

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class PhoneViews(private val context: Context) {

    val padding = dp(20)

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun page(content: View): View = FrameLayout(context).apply {
        fitsSystemWindows = true
        addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun column(build: LinearLayout.() -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, padding)
        build()
    }

    fun title(value: String) = text(value, TITLE_SP)

    fun heading(value: String) = text(value, HEADING_SP)

    fun text(value: String = "", size: Float = BODY_SP) = TextView(context).apply {
        text = value
        textSize = size
        setPadding(0, padding / 2, 0, padding / 2)
    }

    fun button(title: String = "", onClick: () -> Unit = {}) = Button(context).apply {
        text = title
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = padding / 3
            bottomMargin = padding / 3
        }
    }

    companion object {
        const val TITLE_SP = 28f
        const val HEADING_SP = 20f
        const val BODY_SP = 15f
        const val ITEM_SP = 17f
    }
}
