import androidx.compose.ui.window.ComposeUIViewController
import com.p2ptransfer.discovery.DiscoveryManager
import com.p2ptransfer.discovery.IosDiscoveryManager
import com.p2ptransfer.transfer.FileTransferEngine
import com.p2ptransfer.transfer.IosFileIO
import com.p2ptransfer.transfer.PlatformFileIO
import com.p2ptransfer.ui.P2PTransferApp
import org.koin.core.context.startKoin
import org.koin.dsl.module

private var koinStarted = false

fun MainViewController() = ComposeUIViewController {
    if (!koinStarted) {
        startKoin {
            modules(
                module {
                    single<DiscoveryManager> { IosDiscoveryManager() }
                    single<PlatformFileIO> { IosFileIO() }
                    single { FileTransferEngine(get()) }
                }
            )
        }
        koinStarted = true
    }
    P2PTransferApp()
}
