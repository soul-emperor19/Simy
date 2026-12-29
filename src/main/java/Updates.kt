package app.simy.study

// GitHub Releases is the single source for both startup checks and admin attachments.
@androidx.compose.runtime.Composable
internal fun currentRelease(enabled:Boolean):PublishedBuild? {
    val state=androidx.compose.runtime.produceState<PublishedBuild?>(null,enabled) {
        value=null
        if(enabled)value=runCatching {latestBuild()}.getOrNull()
    }
    return state.value
}
