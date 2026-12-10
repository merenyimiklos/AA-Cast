package hu.tukor.aacast.car.activity

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import hu.tukor.aacast.car.activity.CarViews.Companion.PADDING_PX

class ListOverlay(private val context: Context, private val views: CarViews, backButton: (onClick: () -> Unit) -> ImageButton) {

    private val title = views.text(26f)
    private val items = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        setPadding(PADDING_PX, PADDING_PX / 2, PADDING_PX, 0)
        visibility = View.GONE
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(backButton { close() })
            addView(title)
        })
        addView(ScrollView(context).apply { addView(items) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    var isOpen = false
        private set

    fun open(titleText: String) {
        isOpen = true
        title.text = titleText
        items.removeAllViews()
        view.visibility = View.VISIBLE
    }

    fun close() {
        isOpen = false
        view.visibility = View.GONE
    }

    fun addText(text: String) {
        items.addView(views.text(20f, text))
    }

    fun addRow(title: CharSequence, subtitle: String?, image: ImageView, onClick: () -> Unit) {
        val rowPx = views.dp(ROW_DP)
        items.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, PADDING_PX / 4, 0, PADDING_PX / 4)
            isClickable = true
            setOnClickListener { onClick() }
            addView(image, LinearLayout.LayoutParams(rowPx, rowPx))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(PADDING_PX, 0, 0, 0)
                addView(views.text(22f, title))
                subtitle?.let { addView(views.text(16f, it).apply { setTextColor(Color.LTGRAY) }) }
            })
        })
    }

    private companion object {
        const val ROW_DP = 64
    }
}
