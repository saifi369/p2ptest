package com.p2ptransfer.discovery

/**
 * expect declaration — each platform provides its own factory.
 */
expect class DiscoveryManagerFactory {
    fun create(): DiscoveryManager
}
