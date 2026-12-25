package local.dgg.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

// Android's "Remove animations" setting turns all of these off by itself.

/** One page replacing another. Going [forward] it comes in from the right, going back from the left. */
fun slide(forward: Boolean): ContentTransform {
    val way = if (forward) 1 else -1
    return (slideInHorizontally(tween(220)) { way * it / 5 } + fadeIn(tween(220))) togetherWith
        (slideOutHorizontally(tween(220)) { -way * it / 5 } + fadeOut(tween(110)))
}

/** Opens up to show [value], and folds away when it becomes null. */
@Composable
fun <T : Any> Appear(value: T?, content: @Composable (T) -> Unit) {
    // Still needed while folding away.
    val last = remember { object { var value: T? = null } }
    if (value != null) last.value = value
    AnimatedVisibility(value != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        last.value?.let { content(it) }
    }
}
