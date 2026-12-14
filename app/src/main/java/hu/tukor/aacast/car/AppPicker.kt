package hu.tukor.aacast.car

import android.widget.ImageView
import hu.tukor.aacast.R
import hu.tukor.aacast.car.views.ListOverlay

fun ListOverlay.showAppPicker(controller: CarController, besideMap: Boolean = false) {
    val pm = context.packageManager
    val title = if (besideMap) {
        context.getString(R.string.picker_beside_map_title, CarApps.label(pm, CarApps.MAPS))
    } else {
        context.getString(R.string.picker_title)
    }
    open(title)
    for (pkg in CarApps.pickerOrder(context, withMap = !besideMap)) {
        val info = CarApps.info(pm, pkg) ?: continue
        val icon = ImageView(context).apply { setImageDrawable(pm.getApplicationIcon(info)) }
        if (pkg == CarApps.MAPS) {
            addRow(pm.getApplicationLabel(info), null, icon) {
                if (controller.addMapBesideCurrentApp()) close() else showAppPicker(controller, besideMap = true)
            }
        } else {
            addRow(pm.getApplicationLabel(info), CarApps.drmNote(context, pkg), icon) {
                close()
                controller.pick(pkg, besideMap)
            }
        }
    }
}
