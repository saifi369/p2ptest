package com.p2ptransfer.discovery

import android.content.Context

actual class DiscoveryManagerFactory(private val context: Context) {
    actual fun create(): DiscoveryManager = AndroidDiscoveryManager(context)
}
