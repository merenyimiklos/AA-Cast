package hu.tukor.aacast.car.activity

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

class CarViews(private val context: Context) {

    val buttonPx: Int get() = dp(BUTTON_DP)

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun text(size: Float, value: CharSequence = "") = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = size
        text = value
    }

    fun actionButton(title: String, onClick: () -> Unit) = Button(context).apply {
        text = title
        textSize = 20f
        setOnClickListener { onClick() }
    }

    fun iconButton(res: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageDrawable(requireNotNull(ContextCompat.getDrawable(context, res)).mutate())
        setColorFilter(Color.WHITE)
        setBackgroundColor(Color.TRANSPARENT)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val padding = buttonPx / 4
        setPadding(padding, padding, padding, padding)
        layoutParams = LinearLayout.LayoutParams(buttonPx, buttonPx)
        setOnClickListener { onClick() }
    }

    fun roundedBackground(alpha: Int, gray: Int, radius: Float) = GradientDrawable().apply {
        setColor(Color.argb(alpha, gray, gray, gray))
        cornerRadius = radius
    }

    companion object {
        const val PADDING_PX = 32
        private const val BUTTON_DP = 44
    }
}
