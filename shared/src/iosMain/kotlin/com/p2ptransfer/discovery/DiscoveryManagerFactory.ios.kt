package com.p2ptransfer.discovery

actual class DiscoveryManagerFactory {
    actual fun create(): DiscoveryManager = IosDiscoveryManager()
}
