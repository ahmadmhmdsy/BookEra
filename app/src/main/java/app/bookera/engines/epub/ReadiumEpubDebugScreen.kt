package app.bookera.engines.epub

import android.content.ContentUris
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

private const val TAG = "ReadiumEpubDebug"
private const val FRAGMENT_TAG = "readium_epub_debug_fragment"

private sealed interface ReadiumEpubDebugUiState {
    data object Loading : ReadiumEpubDebugUiState
    data class Ready(
        val publication: Publication,
        val sourceLabel: String
    ) : ReadiumEpubDebugUiState

    data class Error(val message: String) : ReadiumEpubDebugUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadiumEpubDebugScreen(
    onNavigateBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var uiState by remember { mutableStateOf<ReadiumEpubDebugUiState>(ReadiumEpubDebugUiState.Loading) }
    var navigatorFragment by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    val currentLocator: Locator? = navigatorFragment
        ?.currentLocator
        ?.collectAsStateWithLifecycle()
        ?.value

    LaunchedEffect(reloadNonce) {
        uiState = ReadiumEpubDebugUiState.Loading
        navigatorFragment = null
        uiState = runCatching {
            openSampleEpubWithReadium(context.applicationContext)
        }.fold(
            onSuccess = { (publication, sourceLabel) ->
                Log.i(
                    TAG,
                    "Opened EPUB '${publication.metadata.title}' from $sourceLabel; spine=${publication.readingOrder.size}"
                )
                ReadiumEpubDebugUiState.Ready(publication = publication, sourceLabel = sourceLabel)
            },
            onFailure = { err ->
                Log.e(TAG, "Failed to open sample.epub with Readium", err)
                ReadiumEpubDebugUiState.Error(err.message ?: err::class.java.simpleName)
            }
        )
    }

    DisposableEffect(uiState) {
        val pub = (uiState as? ReadiumEpubDebugUiState.Ready)?.publication
        onDispose {
            pub?.close()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    val titleText = (uiState as? ReadiumEpubDebugUiState.Ready)
                        ?.publication
                        ?.metadata
                        ?.title
                        ?.takeIf { it.isNotBlank() }
                        ?: "Readium 3.x EPUB Debug"
                    Text(
                        text = titleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("readium_debug_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { reloadNonce++ },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("readium_debug_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Reload sample.epub"
                        )
                    }
                }
            )
        },
        bottomBar = {
            val nav = navigatorFragment
            if (uiState is ReadiumEpubDebugUiState.Ready && nav != null) {
                BottomAppBar {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { nav.goBackward(animated = true) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("readium_debug_prev_page")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous page"
                            )
                        }
                        val progression = currentLocator?.locations?.totalProgression
                        val label = buildString {
                            append(currentLocator?.title?.takeIf { it.isNotBlank() } ?: currentLocator?.href?.toString() ?: "Page")
                            if (progression != null) {
                                append(" (${(progression * 100).toInt()}%)")
                            }
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .testTag("readium_debug_location")
                        )
                        IconButton(
                            onClick = { nav.goForward(animated = true) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("readium_debug_next_page")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next page"
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                ReadiumEpubDebugUiState.Loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag("readium_debug_loading")
                    )
                }

                is ReadiumEpubDebugUiState.Error -> {
                    Text(
                        text = "Error opening Download/BookEra-test/sample.epub:\n${state.message}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                            .testTag("readium_debug_error")
                    )
                }

                is ReadiumEpubDebugUiState.Ready -> {
                    if (activity == null) {
                        Text(
                            text = "Host Context is not a FragmentActivity; cannot attach EpubNavigatorFragment.",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                                .testTag("readium_debug_no_activity")
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = "Source: ${state.sourceLabel} | Reading order: ${state.publication.readingOrder.size} items",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                            ReadiumEpubNavigatorHost(
                                activity = activity,
                                publication = state.publication,
                                onNavigatorReady = { navigatorFragment = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .testTag("readium_debug_navigator_host")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadiumEpubNavigatorHost(
    activity: FragmentActivity,
    publication: Publication,
    onNavigatorReady: (EpubNavigatorFragment?) -> Unit,
    modifier: Modifier = Modifier
) {
    val containerId = rememberSaveable { View.generateViewId() }
    var containerAttached by remember { mutableStateOf(false) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FragmentContainerView(ctx).apply {
                id = containerId
            }
        },
        update = { containerAttached = true }
    )

    DisposableEffect(activity, publication, containerId, containerAttached) {
        if (!containerAttached) {
            onDispose {}
        } else {
            val fm = activity.supportFragmentManager
            val factory = EpubNavigatorFactory(publication)
            val fragmentFactory = factory.createFragmentFactory(
                initialLocator = null
            )
            fm.fragmentFactory = fragmentFactory

            val existing = fm.findFragmentByTag(FRAGMENT_TAG) as? EpubNavigatorFragment
            val fragment = existing ?: (fragmentFactory.instantiate(
                activity.classLoader,
                EpubNavigatorFragment::class.java.name
            ) as EpubNavigatorFragment)

            if (!fragment.isAdded) {
                fm.beginTransaction()
                    .replace(containerId, fragment, FRAGMENT_TAG)
                    .commitNowAllowingStateLoss()
            }

            val inputListener = object : InputListener {
                override fun onTap(event: TapEvent): Boolean {
                    val width = fragment.publicationView.width.takeIf { it > 0 } ?: return false
                    return when {
                        event.point.x < width * 0.25f -> fragment.goBackward(animated = true)
                        event.point.x > width * 0.75f -> fragment.goForward(animated = true)
                        else -> false
                    }
                }
            }
            fragment.addInputListener(inputListener)
            onNavigatorReady(fragment)

            onDispose {
                fragment.removeInputListener(inputListener)
                onNavigatorReady(null)
                if (!fm.isStateSaved && !activity.isDestroyed) {
                    fm.findFragmentByTag(FRAGMENT_TAG)?.let { attached ->
                        fm.beginTransaction()
                            .remove(attached)
                            .commitNowAllowingStateLoss()
                    }
                }
            }
        }
    }
}

private suspend fun openSampleEpubWithReadium(context: Context): Pair<Publication, String> =
    withContext(Dispatchers.IO) {
        val httpClient = DefaultHttpClient()
        val assetRetriever = AssetRetriever(
            contentResolver = context.contentResolver,
            httpClient = httpClient
        )
        val publicationOpener = PublicationOpener(
            publicationParser = DefaultPublicationParser(
                context = context,
                httpClient = httpClient,
                assetRetriever = assetRetriever,
                pdfFactory = null
            )
        )

        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directFile = File(downloadsDir, "BookEra-test/sample.epub")

        val (assetResult, sourceLabel) = if (directFile.exists() && directFile.canRead()) {
            assetRetriever.retrieve(directFile) to directFile.absolutePath
        } else {
            val mediaUri = findSampleEpubMediaStoreUri(context)
                ?: error("File not found or unreadable at ${directFile.absolutePath}")
            val absoluteUrl = mediaUri.toAbsoluteUrl()
                ?: error("Cannot convert MediaStore Uri to Readium AbsoluteUrl: $mediaUri")
            assetRetriever.retrieve(absoluteUrl) to mediaUri.toString()
        }

        val asset = when (assetResult) {
            is Try.Success -> assetResult.value
            is Try.Failure -> error("AssetRetriever failed: ${assetResult.value}")
        }

        when (val openResult = publicationOpener.open(asset, allowUserInteraction = false)) {
            is Try.Success -> openResult.value to sourceLabel
            is Try.Failure -> {
                asset.close()
                error("PublicationOpener failed: ${openResult.value}")
            }
        }
    }

private fun findSampleEpubMediaStoreUri(context: Context) =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("sample.epub", "%BookEra-test%")
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            } else {
                null
            }
        }
    } else {
        null
    }

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
