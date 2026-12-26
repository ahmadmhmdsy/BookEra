package app.bookera.ui.screens.reader

import android.content.Context
import android.content.ContextWrapper
import android.view.ActionMode
import android.view.Menu
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import app.bookera.R
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.BookAnnotation
import app.bookera.engines.readium.ReadiumBook
import app.bookera.engines.readium.ReadiumFonts
import app.bookera.engines.readium.ReadiumLocatorMapper
import app.bookera.ui.theme.LocalAppThemeTokens
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.epub.EpubDefaults
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.util.BaseActionModeCallback
import org.readium.r2.shared.ExperimentalReadiumApi

private const val READIUM_FRAGMENT_TAG_PREFIX = "bookera_readium_"

/**
 * Hosts the Readium EpubNavigatorFragment in Compose. Each opened publication gets a fresh
 * fragment and unique tag; restored fragments are removed rather than reused so the fragment
 * always points at the current publication and font container.
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
internal fun ReadiumNavigatorHost(
    book: ReadiumBook,
    settings: AppSettings,
    isArabicBook: Boolean,
    initialLocator: Locator?,
    annotations: List<BookAnnotation>,
    searchResults: List<Locator>,
    activeSearchResultIndex: Int,
    isSearchVisible: Boolean,
    viewModel: ReadiumReaderViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tokens = LocalAppThemeTokens.current
    val fragmentActivity = remember(context) { context.findFragmentActivity() }
    val fragmentManager = fragmentActivity?.supportFragmentManager ?: return
    val currentViewModel by rememberUpdatedState(viewModel)
    val currentSettings by rememberUpdatedState(settings)
    val currentIsArabic by rememberUpdatedState(isArabicBook)

    key(book.generation) {
        val tag = "${READIUM_FRAGMENT_TAG_PREFIX}${book.fileHash}_${book.generation}"
        val fragmentRef = remember { mutableStateOf<EpubNavigatorFragment?>(null) }
        var appliedPreferences by remember {
            mutableStateOf(ReadiumPreferencesMapper.map(settings, isArabicBook, book.isFixedLayout))
        }

        val initialReadiumLocator = remember {
            initialLocator?.let { ReadiumLocatorMapper(book.publication, book.fileHash).toReadium(it) }
        }
        val initialPreferences = remember {
            ReadiumPreferencesMapper.map(settings, isArabicBook, book.isFixedLayout)
        }
        val configuration = remember {
            EpubNavigatorFragment.Configuration {
                shouldApplyInsetsPadding = false
                ReadiumFonts.declare(this, book.fonts)
                selectionActionModeCallback = object : BaseActionModeCallback() {
                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                        // The native floating toolbar is emptied and hidden; BookEra's Compose
                        // selection toolbar provides the highlight, note and share actions.
                        menu.clear()
                        mode.hide(0)
                        currentViewModel.onSelectionStarted()
                        return true
                    }

                    override fun onDestroyActionMode(mode: ActionMode) {
                        currentViewModel.onSelectionEnded()
                    }
                }
            }
        }
        val decorationMapper = remember(book) {
            ReadiumDecorationMapper(ReadiumLocatorMapper(book.publication, book.fileHash)::toReadium)
        }
        val annotationDecorations = remember(annotations, decorationMapper) {
            decorationMapper.annotationDecorations(annotations)
        }
        val searchDecorations = remember(
            searchResults,
            activeSearchResultIndex,
            decorationMapper,
            tokens.primary,
            isSearchVisible
        ) {
            if (isSearchVisible) {
                decorationMapper.searchDecorations(
                    results = searchResults,
                    activeIndex = activeSearchResultIndex,
                    searchTint = tokens.primary.toArgb()
                )
            } else {
                emptyList()
            }
        }
        val decorationListener = remember {
            object : DecorableNavigator.Listener {
                override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                    if (event.group != ReadiumDecorationMapper.ANNOTATION_GROUP) return false
                    val annotationId = ReadiumDecorationMapper.annotationIdFromDecorationId(event.decoration.id)
                        ?: return false
                    val annotation = currentViewModel.uiState.value.quotesAndNotes
                        .firstOrNull { it.id == annotationId }
                        ?: return false
                    currentViewModel.editAnnotation(annotation)
                    return true
                }
            }
        }
        val factory = remember {
            EpubNavigatorFactory(
                publication = book.publication,
                configuration = EpubNavigatorFactory.Configuration(defaults = EpubDefaults())
            ).createFragmentFactory(
                initialLocator = initialReadiumLocator,
                initialPreferences = initialPreferences,
                configuration = configuration
            )
        }
        val inputListener = remember {
            object : InputListener {
                override fun onTap(event: TapEvent): Boolean {
                    val width = fragmentRef.value?.view?.width ?: return false
                    if (width <= 0) return false
                    val x = event.point.x
                    val zone = when {
                        x < width * 0.25f -> TapZone.LEFT
                        x > width * 0.75f -> TapZone.RIGHT
                        else -> TapZone.CENTER
                    }
                    currentViewModel.onTapZone(zone)
                    return true
                }
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                val fragment = fragmentRef.value
                fragmentRef.value = null
                if (fragment != null) {
                    currentViewModel.detachNavigator(fragment)
                    runCatching {
                        if (fragment.isAdded) {
                            fragmentManager.beginTransaction()
                                .remove(fragment)
                                .commitAllowingStateLoss()
                        }
                    }
                }
            }
        }

        AndroidView(
            modifier = modifier,
            factory = { viewContext ->
                val container = FragmentContainerView(viewContext).apply {
                    id = R.id.readium_navigator_container
                }
                container.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            v.removeOnAttachStateChangeListener(this)
                            v.post { attachIfNeeded(container, fragmentManager, tag, factory, fragmentRef, inputListener, currentViewModel) }
                        }

                        override fun onViewDetachedFromWindow(v: View) = Unit
                    }
                )
                container
            },
            update = { container ->
                if (container.isAttachedToWindow) {
                    container.post {
                        attachIfNeeded(container, fragmentManager, tag, factory, fragmentRef, inputListener, currentViewModel)
                    }
                }
            }
        )

        val fragment = fragmentRef.value
        LaunchedEffect(fragment) {
            fragment?.currentLocator?.collect { locator ->
                currentViewModel.onReadiumLocatorChanged(locator)
            }
        }
        LaunchedEffect(fragment) {
            val attached = fragment ?: return@LaunchedEffect
            attached.addDecorationListener(ReadiumDecorationMapper.ANNOTATION_GROUP, decorationListener)
        }
        DisposableEffect(fragment) {
            val attached = fragment
            onDispose { attached?.removeDecorationListener(decorationListener) }
        }
        LaunchedEffect(fragment, annotationDecorations) {
            val attached = fragment ?: return@LaunchedEffect
            attached.applyDecorations(
                annotationDecorations,
                ReadiumDecorationMapper.ANNOTATION_GROUP
            )
        }
        LaunchedEffect(fragment, searchDecorations) {
            val attached = fragment ?: return@LaunchedEffect
            attached.applyDecorations(searchDecorations, ReadiumDecorationMapper.SEARCH_GROUP)
        }
        LaunchedEffect(fragment, currentSettings, currentIsArabic) {
            val attached = fragment ?: return@LaunchedEffect
            val preferences = ReadiumPreferencesMapper.map(
                settings = currentSettings,
                isArabicBook = currentIsArabic,
                isFixedLayout = book.isFixedLayout
            )
            if (preferences != appliedPreferences) {
                appliedPreferences = preferences
                attached.submitPreferences(preferences)
            }
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
private fun attachIfNeeded(
    container: FragmentContainerView,
    fragmentManager: FragmentManager,
    tag: String,
    factory: androidx.fragment.app.FragmentFactory,
    fragmentRef: androidx.compose.runtime.MutableState<EpubNavigatorFragment?>,
    inputListener: InputListener,
    viewModel: ReadiumReaderViewModel
) {
    if (fragmentRef.value != null || !container.isAttachedToWindow || fragmentManager.isStateSaved) return
    // A rotation/process-death restore can bring back a navigator bound to a stale publication
    // and font container; replace it with a fresh one bound to the current publication.
    val stale = fragmentManager.fragments.filter { fragment ->
        fragment is EpubNavigatorFragment && fragment.tag?.startsWith(READIUM_FRAGMENT_TAG_PREFIX) == true
    }
    if (stale.isNotEmpty()) {
        runCatching {
            val transaction = fragmentManager.beginTransaction()
            stale.forEach { transaction.remove(it) }
            transaction.commitNowAllowingStateLoss()
        }
    }
    if (fragmentRef.value != null || fragmentManager.isStateSaved) return
    val fragment = runCatching {
        factory.instantiate(
            container.context.classLoader,
            EpubNavigatorFragment::class.java.name
        ) as EpubNavigatorFragment
    }.getOrNull() ?: return
    val added = runCatching {
        fragmentManager.beginTransaction()
            .add(R.id.readium_navigator_container, fragment, tag)
            .commitNowAllowingStateLoss()
    }.isSuccess
    if (!added) return
    fragment.addInputListener(inputListener)
    fragmentRef.value = fragment
    viewModel.attachNavigator(fragment)
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return current as? FragmentActivity
}
