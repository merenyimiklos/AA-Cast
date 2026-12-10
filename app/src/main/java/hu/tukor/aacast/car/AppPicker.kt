package hu.tukor.aacast.car

import android.widget.ImageView
import hu.tukor.aacast.car.views.ListOverlay

fun ListOverlay.showAppPicker(controller: CarController, besideMap: Boolean = false) {
    open(if (besideMap) "Mi legyen a Térkép mellett?" else "Mi fusson az autón?")
    val pm = context.packageManager
    for (pkg in CarApps.pickerOrder(context, withMap = !besideMap)) {
        val info = CarApps.info(pm, pkg) ?: continue
        val icon = ImageView(context).apply { setImageDrawable(pm.getApplicationIcon(info)) }
        if (pkg == CarApps.MAPS) {
            addRow("Térkép", null, icon) {
                if (controller.addMapBesideCurrentApp()) close() else showAppPicker(controller, besideMap = true)
            }
        } else {
            addRow(pm.getApplicationLabel(info), CarApps.drmNote(pkg), icon) {
                close()
                controller.pick(pkg, besideMap)
            }
        }
    }
}
