package mihon.app.shizuku

import android.app.Service
import android.content.Context
import eu.kanade.tachiyomi.extension.installer.Installer

/**
 * No-op Shizuku support used when the app is built without `-Pinclude-shizuku`, so that the hidden
 * system API based installer, its AIDL service and the Shizuku libraries aren't packaged.
 */
object ShizukuSupport {

    const val IS_INCLUDED = false

    @Suppress("UNUSED_PARAMETER")
    fun isInstalled(context: Context): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun createInstaller(service: Service): Installer? = null
}
