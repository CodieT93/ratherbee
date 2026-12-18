package com.codie.ratherbee.updater

import android.app.Activity

object UpdateChecker {
    fun checkBeforeLaunch(
        activity: Activity,
        onStatus: (String) -> Unit,
        onProceed: () -> Unit
    ) {
        // Play Store flavor: updates are delivered by Google Play.
        onStatus("Starting Ratherbee...")
        onProceed()
    }

    fun checkManually(activity: Activity) {
        // No-op on Play flavour.
    }
}
