package com.modulamobile.updater

object UpdateConfig {

    const val OWNER = "Suraj-202211"
    const val REPO  = "Modula-Mobile"

    // Stable release metadata & historical patches index
    const val LATEST_RELEASE_URL = "https://github.com/$OWNER/$REPO/releases/latest/download/release.json"
    const val LATEST_RELEASE_SIG_URL = "$LATEST_RELEASE_URL.sig"
    const val LATEST_PATCHES_URL = "https://github.com/$OWNER/$REPO/releases/latest/download/patches.json"
    const val LATEST_PATCHES_SIG_URL = "$LATEST_PATCHES_URL.sig"
    const val LATEST_UNIVERSAL_APK_URL = "https://github.com/$OWNER/$REPO/releases/latest/download/ModulaMobile.apk"

    // Check interval
    const val CHECK_INTERVAL_HOURS = 6L

    /**
     * Fallback policy: During development and testing, delta patch failures must NOT be silently
     * hidden by downloading 200MB Full APKs. Automatic fallback is only allowed if explicitly enabled.
     */
    var ALLOW_AUTO_FULL_FALLBACK: Boolean = false

    /**
     * Current release channel (Stable, Beta, Nightly).
     */
    var currentChannel: ReleaseChannel = ReleaseChannel.STABLE
}
