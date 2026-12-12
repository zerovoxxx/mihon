package mihon.app.shizuku

import android.app.Service
import android.content.Context
import android.content.pm.PackageManager
import eu.kanade.tachiyomi.extension.installer.Installer
import eu.kanade.tachiyomi.extension.installer.ShizukuInstaller
import rikka.shizuku.ShizukuProvider
import rikka.sui.Sui

/**
 * Entry point to the Shizuku extension installer, included with `-Pinclude-shizuku`.
 */
object ShizukuSupport {

    const val IS_INCLUDED = true

    fun isInstalled(context: Context): Boolean {
        return Sui.isSui() ||
            try {
                context.packageManager.getPermissionInfo(ShizukuProvider.PERMISSION, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
    }

    fun createInstaller(service: Service): Installer? = ShizukuInstaller(service)
}
