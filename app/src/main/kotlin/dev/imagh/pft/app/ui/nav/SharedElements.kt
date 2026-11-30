@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.imagh.pft.app.ui.nav

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.ui.theme.PftMotion
import dev.imagh.pft.app.ui.theme.rememberReducedMotion

/**
 * The keys that pair a shared element on one screen with its counterpart on the next (slice C C6). A key is only
 * a name: two elements with the same key, one leaving and one arriving, are drawn as one element that moves.
 */
internal object SharedElements {
    /** The Transactions tab's add button, and the new-transaction form it grows into. */
    const val ADD = "transaction-add"

    /** A transaction's row in a list, and its detail screen. */
    fun transaction(id: String): String = "transaction-$id"
}

private val LocalSharedTransition = compositionLocalOf<SharedTransitionScope?> { null }
private val LocalSharedVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * How a shared element's bounds move: `PftMotion.gentleBounds`, whatever the two rectangles. It is a composition
 * local only so a test can watch the two rectangles of every shared transition that runs (the layout of a shared
 * element stays at its final place while it is drawn moving, so nothing else can see it); the app never provides one.
 */
internal val LocalSharedBoundsTransform =
    staticCompositionLocalOf { BoundsTransform { _, _ -> PftMotion.gentleBounds } }

/**
 * The container shared elements move in (design system §3.2, `ui/nav`): wraps the navigation host so a screen's
 * [sharedContainer] elements can travel between two destinations. **This file is the only place that opts into
 * `SharedTransitionLayout`** (an experimental API), so an upgrade that changes it touches one file.
 */
@Composable
internal fun SharedElementHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    SharedTransitionLayout(modifier) {
        CompositionLocalProvider(LocalSharedTransition provides this) { content() }
    }
}

/**
 * Marks the content of one navigation destination (or one `AnimatedContent` target), so the [sharedContainer]
 * elements inside it know which screen they belong to. Called as `SharedScreen { ... }` inside a `composable`
 * lambda or an `AnimatedContent` lambda.
 */
@Composable
internal fun AnimatedVisibilityScope.SharedScreen(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSharedVisibility provides this) { content() }
}

/**
 * Makes this element a **container transform** with the element of the same [key] on the screen it navigates to or
 * from (the add button growing into the add form, a row into its detail): its bounds move and resize with
 * `PftMotion.gentle`'s feel, and its content fades with `smooth`.
 *
 * It changes nothing (returns the modifier as it is) when [key] is null, when there is no [SharedElementHost] and
 * [SharedScreen] around it (a catalogue, a test, a preview), or when the user has turned animations off
 * ([rememberReducedMotion]): the screens then simply appear.
 */
@Composable
internal fun Modifier.sharedContainer(key: String?): Modifier {
    val transition = LocalSharedTransition.current
    val visibility = LocalSharedVisibility.current
    val scopes = if (rememberReducedMotion()) null else transition?.let { t -> visibility?.let { v -> t to v } }
    if (key == null || scopes == null) return this
    val (shared, screen) = scopes
    return with(shared) {
        this@sharedContainer.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = screen,
            enter = fadeIn(PftMotion.smooth),
            exit = fadeOut(PftMotion.smooth),
            boundsTransform = LocalSharedBoundsTransform.current,
        )
    }
}

/**
 * `composable` for a destination that has shared elements: the same destination, with [SharedScreen] around its
 * content so its [sharedContainer] elements know their screen.
 *
 * [container] says, for the entry being opened or popped, whether a shared element grows into this screen (the add
 * form opened from the "+", the detail opened from a row). When it does, the screen fades in and out
 * (`PftMotion.containerEnter`, `containerExit`) instead of sliding, so the shared element carries the movement. When
 * it does not (the form opened to edit a transaction, from the detail, where nothing pairs), the host's own slide
 * applies, exactly as for any other destination.
 */
internal fun NavGraphBuilder.sharedComposable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    container: (NavBackStackEntry) -> Boolean = { false },
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(
        route,
        arguments = arguments,
        // Null means the host's transition.
        enterTransition = { if (container(targetState)) PftMotion.containerEnter else null },
        popExitTransition = { if (container(initialState)) PftMotion.containerExit else null },
    ) { entry -> SharedScreen { content(entry) } }
}
