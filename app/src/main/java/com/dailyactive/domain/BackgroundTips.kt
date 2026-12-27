package com.dailyactive.domain

/**
 * Phone makers whose own battery managers stop background apps beyond what stock Android does.
 * Each needs its own "autostart" or "background activity" switch turned on by hand.
 */
enum class OemBattery(val brand: String) {
    XIAOMI("Xiaomi"), OPPO("Oppo"), REALME("Realme"), ONEPLUS("OnePlus"), SAMSUNG("Samsung"), VIVO("Vivo");

    companion object {
        /** From Build.MANUFACTURER and Build.BRAND; sub-brands map to the parent's settings. */
        fun of(manufacturer: String?, brand: String? = null): OemBattery? {
            val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase() }
            fun any(vararg keys: String) = names.any { it in keys }
            return when {
                any("xiaomi", "redmi", "poco") -> XIAOMI
                any("oneplus") -> ONEPLUS
                any("realme") -> REALME
                any("oppo") -> OPPO
                any("vivo", "iqoo") -> VIVO
                any("samsung") -> SAMSUNG
                else -> null
            }
        }
    }
}

/** Ask once, on the first recording, and only if Android still restricts Stryde. Settings can always ask. */
fun shouldAskBatteryOnStart(alreadyAsked: Boolean, ignoringOptimizations: Boolean): Boolean =
    !alreadyAsked && !ignoringOptimizations

/** Notify about an update in the background only once per version. */
fun shouldNotifyUpdate(availableCode: Int, installedCode: Int, lastNotifiedCode: Int): Boolean =
    availableCode > installedCode && availableCode > lastNotifiedCode
