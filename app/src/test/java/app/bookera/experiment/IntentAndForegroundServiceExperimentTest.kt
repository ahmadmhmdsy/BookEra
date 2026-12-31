package app.bookera.experiment

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.scan.ExternalBookIntentOpener
import app.bookera.data.scan.FileHasher
import app.bookera.data.speech.DebugMediaPlaybackService
import app.bookera.debug.startDebugPlaybackService
import app.bookera.MainActivity
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntentAndForegroundServiceExperimentTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var context: Context
    private lateinit var database: BookEraDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `manifest resolves ACTION_VIEW and ACTION_SEND for all 7 mime types to MainActivity`() {
        val pm = context.packageManager
        val mimeTypes = listOf(
            "application/pdf",
            "application/epub+zip",
            "text/plain",
            "application/x-fictionbook+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.comicbook+zip",
            "application/octet-stream"
        )

        for (mime in mimeTypes) {
            for (scheme in listOf("content", "file")) {
                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse("$scheme://example.org/book"), mime)
                }
                val resolvedView = pm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
                assertTrue(
                    "Expected MainActivity to match ACTION_VIEW $scheme + $mime",
                    resolvedView.any { it.activityInfo.name == MainActivity::class.java.name }
                )
            }

            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, Uri.parse("content://example.org/book"))
            }
            val resolvedSend = pm.queryIntentActivities(sendIntent, PackageManager.MATCH_DEFAULT_ONLY)
            assertTrue(
                "Expected MainActivity to match ACTION_SEND + $mime",
                resolvedSend.any { it.activityInfo.name == MainActivity::class.java.name }
            )
        }
    }

    @Test
    fun `ExternalBookIntentOpener hashes file and indexes into Room without duplicating`() = runTest {
        val dir = tempFolder.newFolder("external_books")
        val txtFile = File(dir, "shared_book.txt").apply {
            writeText("Hello from external ACTION_VIEW and ACTION_SEND experiment!", Charsets.UTF_8)
        }
        val expectedHash = FileHasher.computeHashFromFile(txtFile)

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(txtFile), "text/plain")
        }
        val request1 = ExternalBookIntentOpener.extractIncomingBookIntent(viewIntent)!!
        val resolved1 = ExternalBookIntentOpener.resolveAndIndex(
            appContext = context,
            request = request1,
            bookDao = database.bookDao()
        ).getOrThrow()

        assertEquals(expectedHash, resolved1.fileHash)
        assertTrue(resolved1.durable)
        val rowsAfterFirst = database.bookDao().getByFileHash(expectedHash)
        assertEquals(1, rowsAfterFirst.size)
        assertEquals(BookFormat.TXT, rowsAfterFirst.first().format)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, Uri.fromFile(txtFile))
        }
        val request2 = ExternalBookIntentOpener.extractIncomingBookIntent(sendIntent)!!
        val resolved2 = ExternalBookIntentOpener.resolveAndIndex(
            appContext = context,
            request = request2,
            bookDao = database.bookDao()
        ).getOrThrow()

        assertEquals(expectedHash, resolved2.fileHash)
        assertTrue(resolved2.durable)
        assertEquals(1, database.bookDao().getByFileHash(expectedHash).size)
    }

    @Test
    fun `debug bridge requests the media playback foreground service`() {
        var startedIntent: Intent? = null
        val recordingContext = object : ContextWrapper(context) {
            override fun startForegroundService(service: Intent?): ComponentName? {
                startedIntent = service
                return service?.component
            }
        }

        assertTrue(startDebugPlaybackService(recordingContext))
        assertEquals(
            DebugMediaPlaybackService::class.java.name,
            startedIntent?.component?.className
        )
        assertEquals(null, startedIntent?.action)
    }

    @Test
    fun `DebugMediaPlaybackService is declared as mediaPlayback and posts foreground notification`() {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains(Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(perms.contains(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK))

        val serviceInfo = pm.getServiceInfo(
            ComponentName(context, DebugMediaPlaybackService::class.java),
            0
        )
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, serviceInfo.foregroundServiceType)

        val controller = Robolectric.buildService(
            DebugMediaPlaybackService::class.java,
            DebugMediaPlaybackService.startIntent(context)
        ).create().startCommand(0, 0)

        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)
        assertNotNull(shadowService.lastForegroundNotification)
        assertEquals(DebugMediaPlaybackService.NOTIFICATION_ID, shadowService.lastForegroundNotificationId)

        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel(DebugMediaPlaybackService.CHANNEL_ID))

        controller.withIntent(DebugMediaPlaybackService.stopIntent(context)).startCommand(0, 0)
        assertTrue(shadowService.isStoppedBySelf)
    }
}
