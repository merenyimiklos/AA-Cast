package hu.tukor.aacast.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap

class AppPickerScreen(
    carContext: CarContext,
    private val currentApp: String?,
    private val besideMap: Boolean = false,
    private val onAddMap: () -> Unit,
    private val onPick: (pkg: String, withMap: Boolean) -> Unit,
) : Screen(carContext) {

    private val pm = carContext.packageManager

    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        val items = ItemList.Builder()
        for (pkg in CarApps.pickerOrder(carContext, withMap = !besideMap)) {
            val info = CarApps.info(pm, pkg) ?: continue
            items.addItem(if (pkg == CarApps.MAPS) mapItem(info) else appItem(info))
        }
        return GridTemplate.Builder()
            .setTitle(if (besideMap) "Mi legyen a Térkép mellett?" else "Mi fusson az autón?")
            .setHeaderAction(Action.BACK)
            .setSingleList(items.build())
            .build()
    }

    private fun appItem(info: ApplicationInfo): GridItem {
        val item = GridItem.Builder()
            .setTitle(pm.getApplicationLabel(info))
            .setImage(icon(info), GridItem.IMAGE_TYPE_LARGE)
            .setOnClickListener {
                screenManager.pop()
                onPick(info.packageName, besideMap)
            }
        CarApps.drmNote(info.packageName)?.let { item.setText(it) }
        return item.build()
    }

    private fun mapItem(info: ApplicationInfo) = GridItem.Builder()
        .setTitle("Térkép")
        .setImage(icon(info), GridItem.IMAGE_TYPE_LARGE)
        .setOnClickListener {
            screenManager.pop()
            if (currentApp != null) {
                onAddMap()
            } else {
                screenManager.push(AppPickerScreen(carContext, null, besideMap = true, onAddMap, onPick))
            }
        }
        .build()

    private fun icon(info: ApplicationInfo) =
        CarIcon.Builder(IconCompat.createWithBitmap(pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX))).build()

    private companion object {
        const val ICON_PX = 128
    }
}
