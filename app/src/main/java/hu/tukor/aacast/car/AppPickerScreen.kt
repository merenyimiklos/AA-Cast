package hu.tukor.aacast.car

import android.content.Context
import android.content.pm.PackageManager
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
import hu.tukor.aacast.Prefs

/**
 * Mi fusson a második kijelzőn: a telepített videós appok közül lehet választani; ez teljes
 * képernyőn fut. A Térkép bal oldalra kerül a videós app mellé: ha már fut egy (és a Térkép még nem
 * látszik), mellé nyílik; különben megkérdezzük, milyen app legyen mellette. Teljes képernyős
 * Térkép nincs, az az Android Autóban eleve megvan.
 *
 * @param currentApp az épp futó videós app, ha a Térkép még nem látszik mellette (különben null).
 * @param besideMap a második kérdés (a Térkép mellé választunk).
 * @param onPick a választott app, és hogy a Térkép mellette van-e.
 * @param onAddMap a Térkép a már futó app mellé.
 */
class AppPickerScreen(
    carContext: CarContext,
    private val currentApp: String?,
    private val besideMap: Boolean = false,
    private val onAddMap: () -> Unit,
    private val onPick: (pkg: String, withMap: Boolean) -> Unit,
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val pm = carContext.packageManager
        val items = ItemList.Builder()
        for (pkg in order(carContext, withMap = !besideMap)) {
            val info = installed(pm, pkg) ?: continue
            if (pkg == DisplayLink.MAPS) {
                items.addItem(mapItem(pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX)))
                continue
            }
            val icon = IconCompat.createWithBitmap(pm.getApplicationIcon(info).toBitmap(ICON_PX, ICON_PX))
            val item = GridItem.Builder()
                .setTitle(pm.getApplicationLabel(info))
                .setImage(CarIcon.Builder(icon).build(), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener {
                    // Előbb bezárjuk a választót, mert az onPick újabb képernyőt nyithat (pl. videólista).
                    screenManager.pop()
                    onPick(info.packageName, besideMap)
                }
            drmNote(info.packageName)?.let { item.setText(it) }
            items.addItem(item.build())
        }
        @Suppress("DEPRECATION")
        return GridTemplate.Builder()
            .setTitle(if (besideMap) "Mi legyen a Térkép mellett?" else "Mi fusson az autón?")
            .setHeaderAction(Action.BACK)
            .setSingleList(items.build())
            .build()
    }

    private fun mapItem(bitmap: android.graphics.Bitmap) = GridItem.Builder()
        .setTitle("Térkép")
        .setImage(CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build(), GridItem.IMAGE_TYPE_LARGE)
        .setOnClickListener {
            screenManager.pop()
            if (currentApp != null) {
                onAddMap()
            } else {
                screenManager.push(AppPickerScreen(carContext, null, true, onAddMap, onPick))
            }
        }
        .build()

    companion object {
        const val YOUTUBE = "com.google.android.youtube"
        const val SAMSUNG_VIDEO = "com.samsung.android.video"

        /** A Samsung Videólejátszónak nincs saját listája: a kiválasztott fájlt ezzel nyitjuk meg. */
        const val SAMSUNG_PLAYER = "com.samsung.android.video/.player.activity.MoviePlayer"

        // Az alapból felkínált videós appok (és a sorrendjük); a telefonos „Appok az autón” képernyőn
        // bármelyik telepített app hozzáadható. Vezetés közben az autó kb. 6 elemet enged.
        val CANDIDATES = listOf(
            YOUTUBE,
            SAMSUNG_VIDEO,
            "com.sec.android.app.myfiles",
            "com.netflix.mediaclient",
            "com.disney.disneyplus",
            "com.wbd.stream",
            "com.amazon.avod.thirdpartyclient",
            "org.videolan.vlc",
            "com.sec.android.gallery3d",
            "com.android.chrome",
        )

        /** DRM-védett streamerek: a második kijelzőn fekete kép (nem biztonságos kijelző). */
        val DRM_PACKAGES = setOf(
            "com.netflix.mediaclient",
            "com.disney.disneyplus",
            "com.wbd.stream",
            "com.amazon.avod.thirdpartyclient",
        )

        /** Az alapból bejelölt appok: a videós appok és a Térkép. */
        val DEFAULT_SELECTION: Set<String> = (CANDIDATES + DisplayLink.MAPS).toSet()

        /** A telefonon az autóra kiválasztott appok (amíg nem választottak: az alapértelmezés). */
        fun selected(context: Context): Set<String> = Prefs.carApps(context) ?: DEFAULT_SELECTION

        /**
         * A választó sorrendje (csak a kiválasztott és telepített appok): elöl a legutóbb használtak, a
         * legutolsó után a Térkép ([withMap] esetén, ha ki van választva; a listában [DisplayLink.MAPS]
         * jelöli), majd a többi: az ismert videós appok a megszokott sorrendben, utánuk a többi név
         * szerint, a DRM miatt fekete képet adók a végén. Vezetés közben az autó csak az első kb. 6
         * elemet mutatja, így a gyakran használtak mindig elérhetők.
         */
        fun order(context: Context, withMap: Boolean): List<String> {
            val pm = context.packageManager
            val selected = selected(context)
            val apps = selected - DisplayLink.MAPS
            val known = CANDIDATES.filter { it in apps }
            val others = (apps - CANDIDATES.toSet()).sortedBy { pkg ->
                installed(pm, pkg)?.let { pm.getApplicationLabel(it).toString().lowercase() } ?: pkg
            }
            val recent = Prefs.recentApps(context).filter { it in apps }
            val rest = (known + others).filter { it !in recent }.sortedBy { it in DRM_PACKAGES }
            val ordered = (recent + rest).filter { installed(pm, it) != null }
            if (!withMap || DisplayLink.MAPS !in selected || installed(pm, DisplayLink.MAPS) == null) return ordered
            return ordered.take(1) + DisplayLink.MAPS + ordered.drop(1)
        }

        fun installed(pm: PackageManager, pkg: String) = try {
            pm.getApplicationInfo(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

        /** Alcím a választóban, ha az app DRM miatt fekete képet ad. */
        fun drmNote(pkg: String): String? = if (pkg in DRM_PACKAGES) "Fekete kép (DRM)" else null

        private const val ICON_PX = 128
    }
}
