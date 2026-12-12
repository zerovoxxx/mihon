package eu.kanade.tachiyomi.util.system

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class DeviceUtilTest {

    @ParameterizedTest
    @CsvSource(
        "V12.5.3.0.QFGMIXM, 12",
        "V14.0.6.0.TMCCNXM, 14",
        "v13.0.1.0.SKHMIXM, 13",
        "OS1.0.5.0.UNCCNXM, 1",
        "OS2.0.104.0.VNCCNXM, 2",
        "os3.0.1.0.WOCCNXM, 3",
        "' V14.0.6.0.TMCCNXM ', 14",
    )
    fun `parses MIUI and HyperOS major versions`(incremental: String, expected: Int) {
        DeviceUtil.parseMiuiMajorVersion(incremental) shouldBe expected
    }

    @ParameterizedTest
    @CsvSource(
        "eng.builder.20240101.120000",
        "1234567",
        "V",
        "OS",
        "V.1.2",
        "VX.1.2",
        "OSX.0.1",
        "14.0.6.0",
        "''",
    )
    fun `returns null for unrecognised incremental versions`(incremental: String) {
        DeviceUtil.parseMiuiMajorVersion(incremental) shouldBe null
    }

    @Test
    fun `returns null for a missing incremental version`() {
        DeviceUtil.parseMiuiMajorVersion(null) shouldBe null
    }

    @ParameterizedTest
    @CsvSource(
        "Xiaomi, Xiaomi, V14.0.6.0.TMCCNXM",
        "Xiaomi, Redmi, OS1.0.5.0.UNCCNXM",
        "XIAOMI, POCO, OS2.0.104.0.VNCCNXM",
        "unknown, redmi, V12.5.3.0.QFGMIXM",
        "poco, unknown, V13.0.1.0.SKHMIXM",
    )
    fun `detects MIUI and HyperOS on Xiaomi devices`(manufacturer: String, brand: String, incremental: String) {
        DeviceUtil.isMiui(manufacturer, brand, incremental) shouldBe true
    }

    @ParameterizedTest
    @CsvSource(
        // Custom ROMs on Xiaomi devices
        "Xiaomi, Xiaomi, eng.builder.20240101.120000",
        "Xiaomi, Redmi, 1234567",
        // Other manufacturers using similar version schemes
        "samsung, samsung, V14.0.6.0.TMCCNXM",
        "OnePlus, OnePlus, OS1.0.5.0.UNCCNXM",
        "Google, google, 11583682",
    )
    fun `does not detect MIUI on other ROMs or manufacturers`(
        manufacturer: String,
        brand: String,
        incremental: String,
    ) {
        DeviceUtil.isMiui(manufacturer, brand, incremental) shouldBe false
    }

    @Test
    fun `does not detect MIUI with missing build fields`() {
        DeviceUtil.isMiui(null, null, null) shouldBe false
        DeviceUtil.isMiui("Xiaomi", null, null) shouldBe false
        DeviceUtil.isMiui(null, null, "V14.0.6.0.TMCCNXM") shouldBe false
    }
}
