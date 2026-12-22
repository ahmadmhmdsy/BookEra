package app.bookera

import android.app.Application
import android.os.Build
import android.os.StrictMode
import app.bookera.data.diagnostics.CrashEnvironment
import app.bookera.data.diagnostics.CrashReportStore
import app.bookera.di.AppContainer
import app.bookera.BuildConfig
import java.io.File

class BookEraApplication : Application() {
    lateinit var container: AppContainer
        private set

    val crashReports = CrashReportStore(
        CrashEnvironment(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidRelease = Build.VERSION.RELEASE,
            androidSdk = Build.VERSION.SDK_INT
        )
    ) { File(filesDir, "crash/last-crash.txt") }

    override fun onCreate() {
        super.onCreate()
        crashReports.install()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build()
            )
        }
        container = AppContainer(this)
    }

    /** Never called on a device; Robolectric calls it after each test, where handlers would pile up. */
    override fun onTerminate() {
        crashReports.uninstall()
        super.onTerminate()
    }
}
