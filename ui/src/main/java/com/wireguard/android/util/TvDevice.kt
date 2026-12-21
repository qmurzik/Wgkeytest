/*
 * Copyright © 2026.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.util

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Whether this is a TV: a television UI mode, or a leanback device that reports
 * another mode (some boxes do). The main screen uses the same test to pick what
 * it shows, so a screen asked the question here agrees with it.
 */
fun Context.isTv(): Boolean {
    val uiType = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    return uiType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

/** TV boxes must request landscape explicitly; phones retain portrait. */
@Suppress("SourceLockedOrientationActivity")
fun Activity.lockPortraitOnPhone() {
    requestedOrientation = if (isTv()) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

/** Some Leanback boxes incorrectly report NORMAL UI mode. */
fun Context.tvLayoutWrapped(): Context {
    if (!isTv() || resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION) return this
    return createConfigurationContext(Configuration(resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_TELEVISION
    })
}

fun android.widget.TextView.tvRemoteFocus() {
    isFocusable = true
    minHeight = (56 * resources.displayMetrics.density).toInt()
    backgroundTintList = null
    setBackgroundResource(com.wireguard.android.R.drawable.wgk_tv_focus_outline_bg)
    setTextColor(context.getColor(com.wireguard.android.R.color.wgk_on_surface))
}
