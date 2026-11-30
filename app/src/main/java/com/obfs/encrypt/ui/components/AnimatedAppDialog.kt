package com.obfs.encrypt.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Keep the dialog mounted until its exit has finished, including confirmation. */
@Composable
fun AnimatedAppDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable (close: (() -> Unit) -> Unit) -> Unit
) {
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = { action ->
        if (pendingAction == null) {
            pendingAction = action
            visibility.targetState = false
        }
    }
    LaunchedEffect(visibility.isIdle, visibility.currentState, pendingAction) {
        if (visibility.isIdle && !visibility.currentState) pendingAction?.invoke()
    }
    Dialog(onDismissRequest = { close(onDismissRequest) }, properties = properties) {
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.96f, animationSpec = tween(220, easing = FastOutSlowInEasing)
            ),
            exit = fadeOut(tween(140)) + scaleOut(
                targetScale = 0.98f, animationSpec = tween(160, easing = FastOutSlowInEasing)
            )
        ) {
            content(close)
        }
    }
}
