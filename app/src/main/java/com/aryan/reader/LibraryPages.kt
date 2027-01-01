package com.aryan.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.aryan.reader.shared.ui.LocalSharedStringResolver
import com.aryan.reader.shared.ui.SharedStringResolver
import kotlinx.coroutines.flow.MutableStateFlow

/** Areas that live next to the library sections: same drawer, a menu button instead of a back arrow. */
enum class LibraryPage { SETTINGS, FONTS, STATS, RANOBE, MANGA_PASSION }

/** Lets code outside the library screen (notification, widget) ask for one of the areas. */
internal object LibraryPageRequests {
    val pending = MutableStateFlow<LibraryPage?>(null)

    fun open(page: LibraryPage) {
        pending.value = page
    }

    fun consume() {
        pending.value = null
    }
}

@Composable
internal fun DrawerMenuButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.drawer_open_menu))
    }
}

/**
 * Switches between the library (null) and an area with a Material "fade through".
 * Each side keeps its saved state, so scroll positions survive a visit elsewhere.
 */
@Composable
internal fun LibraryPageHost(
    page: LibraryPage?,
    pageContent: @Composable (LibraryPage) -> Unit,
    libraryContent: @Composable () -> Unit,
) {
    val stateHolder = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = page,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        transitionSpec = {
            (fadeIn(tween(280, delayMillis = 70)) +
                scaleIn(tween(360, delayMillis = 70, easing = FastOutSlowInEasing), initialScale = 0.94f) +
                slideInVertically(tween(360, delayMillis = 70, easing = FastOutSlowInEasing)) { it / 24 }) togetherWith
                fadeOut(tween(90))
        },
        label = "libraryPages",
    ) { shown ->
        stateHolder.SaveableStateProvider(shown?.name ?: "library") {
            Box(Modifier.fillMaxSize()) {
                if (shown == null) libraryContent() else pageContent(shown)
            }
        }
    }
}

/** Gives shared (multiplatform) screens the translated Android strings. */
@Composable
internal fun AndroidSharedStrings(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    CompositionLocalProvider(
        LocalSharedStringResolver provides SharedStringResolver(
            resolve = { name ->
                val id = context.resources.getIdentifier(name, "string", context.packageName)
                if (id == 0) null else context.resources.getString(id)
            },
        ),
        content = content,
    )
}
