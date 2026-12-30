package app.bookera.debug

import android.content.Context

// T20b benchmark build: same non-debug stub as the release source set, because `benchmark` is a
// build type (not a release variant) and main code imports startDebugPlaybackService.
@Suppress("UNUSED_PARAMETER")
fun startDebugPlaybackService(context: Context): Boolean = false
