package com.p2ptransfer.android

import android.app.Application
import com.p2ptransfer.discovery.DiscoveryManagerFactory
import com.p2ptransfer.transfer.AndroidFileIO
import com.p2ptransfer.transfer.FileTransferEngine
import com.p2ptransfer.transfer.PlatformFileIO
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class P2PTransferApp : Application() {

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidContext(this@P2PTransferApp)
            modules(
                module {
                    single { DiscoveryManagerFactory(get()) }
                    single { get<DiscoveryManagerFactory>().create() }
                    single<PlatformFileIO> { AndroidFileIO(get()) }
                    single { FileTransferEngine(get()) }
                }
            )
        }
    }
}
