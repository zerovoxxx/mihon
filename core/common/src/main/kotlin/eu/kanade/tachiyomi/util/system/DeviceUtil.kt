package eu.kanade.tachiyomi.util.system

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.core.content.getSystemService

object DeviceUtil {

    /**
     * Whether the device runs MIUI or HyperOS, based on public [Build] fields only.
     */
    val isMiui: Boolean by lazy {
        isMiui(Build.MANUFACTURER, Build.BRAND, Build.VERSION.INCREMENTAL)
    }

    /**
     * Extracts the MIUI/HyperOS major version code from a string like "V12.5.3.0.QFGMIXM" or
     * "OS2.0.104.0.VNCCNXM".
     *
     * @return MIUI/HyperOS major version code (e.g., 13) or null if can't be parsed.
     */
    val miuiMajorVersion: Int? by lazy {
        if (!isMiui) return@lazy null

        parseMiuiMajorVersion(Build.VERSION.INCREMENTAL)
    }

    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")

    // MIUI builds look like "V14.0.6.0.TMCCNXM", HyperOS builds like "OS1.0.5.0.UNCCNXM"
    private val MIUI_INCREMENTAL_REGEX = Regex("""^(?:V|OS)(\d+)\.\d+""", RegexOption.IGNORE_CASE)

    internal fun isMiui(manufacturer: String?, brand: String?, incremental: String?): Boolean {
        val isXiaomiDevice = XIAOMI_BRANDS.any { it.equals(manufacturer, ignoreCase = true) } ||
            XIAOMI_BRANDS.any { it.equals(brand, ignoreCase = true) }
        return isXiaomiDevice && parseMiuiMajorVersion(incremental) != null
    }

    internal fun parseMiuiMajorVersion(incremental: String?): Int? {
        if (incremental == null) return null
        return MIUI_INCREMENTAL_REGEX.find(incremental.trim())
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
    }

    val isSamsung: Boolean by lazy {
        Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    }

    val oneUiVersion: Double? by lazy {
        try {
            val semPlatformIntField = Build.VERSION::class.java.getDeclaredField("SEM_PLATFORM_INT")
            val version = semPlatformIntField.getInt(null) - 90000
            if (version < 0) {
                1.0
            } else {
                ((version / 10000).toString() + "." + version % 10000 / 100).toDouble()
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * A list of package names that may be incorrectly resolved as usable browsers by
     * the system.
     *
     * If these are resolved for [android.content.Intent.ACTION_VIEW], it prevents the
     * system from opening a proper browser or any usable app .
     *
     * Some of them may only be present on certain manufacturer's devices.
     */
    val invalidDefaultBrowsers = listOf(
        "android",
        // Honor
        "com.hihonor.android.internal.app",
        // Huawei
        "com.huawei.android.internal.app",
        // Lenovo
        "com.zui.resolver",
        // Infinix
        "com.transsion.resolver",
        // Xiaomi Redmi
        "com.android.intentresolver",
    )

    /**
     * ActivityManager#isLowRamDevice is based on a system property, which isn't
     * necessarily trustworthy. 1GB is supposedly the regular threshold.
     *
     * Instead, we consider anything with less than 3GB of RAM as low memory
     * considering how heavy image processing can be.
     */
    fun isLowRamDevice(context: Context): Boolean {
        val memInfo = ActivityManager.MemoryInfo()
        context.getSystemService<ActivityManager>()!!.getMemoryInfo(memInfo)
        val totalMemBytes = memInfo.totalMem
        return totalMemBytes < 3L * 1024 * 1024 * 1024
    }
}
