package org.blaykie.nativeapp

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.animateContentSize
import kotlinx.coroutines.launch
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

internal fun animationsEnabled(userEnabled: Boolean, systemScale: Float?): Boolean = userEnabled && systemScale != 0f
internal val LocalAnimationsEnabled = staticCompositionLocalOf { true }
internal val LocalSystemAnimationsEnabled = staticCompositionLocalOf { true }
internal val LocalVibrationEnabled = staticCompositionLocalOf { false }
internal enum class HapticEvent { CITATION_SAVED, ITEM_SAVED }
internal fun shouldVibrate(enabled: Boolean, event: HapticEvent): Boolean = enabled && event in HapticEvent.entries
internal fun successHaptic(haptic: HapticFeedback, enabled: Boolean, event: HapticEvent) {
    if (shouldVibrate(enabled, event)) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
}

@Composable
internal fun rememberSystemAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    fun read(): Boolean = runCatching {
        animationsEnabled(true, AndroidSettings.Global.getFloat(resolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE))
    }.getOrDefault(true)
    var enabled by remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { enabled = read() }
        }
        runCatching { resolver.registerContentObserver(AndroidSettings.Global.getUriFor(AndroidSettings.Global.ANIMATOR_DURATION_SCALE), false, observer) }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }
    return enabled
}

/** Does not consume events; the component's own click and ripple continue to work. */
internal fun Modifier.pressFeedback(): Modifier = composed {
    val enabled = LocalAnimationsEnabled.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (enabled && pressed) .97f else 1f,
        animationSpec = tween(if (enabled) 140 else 0, easing = FastOutSlowInEasing), label = "Press")
    this.pointerInput(enabled) {
        if (enabled) awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            pressed = true
            try { waitForUpOrCancellation() } finally { pressed = false }
        } else pressed = false
    }.graphicsLayer { scaleX = scale; scaleY = scale }
}

internal fun Modifier.expandMotion(): Modifier = composed {
    if (LocalAnimationsEnabled.current) this.then(
        Modifier.animateContentSize(animationSpec = tween(200, easing = FastOutSlowInEasing))
    ) else this
}

internal fun Modifier.appearMotion(scaleIn: Boolean = false): Modifier = composed {
    val enabled = LocalAnimationsEnabled.current
    val alpha = remember { androidx.compose.animation.core.Animatable(if (enabled) 0f else 1f) }
    val scale = remember { androidx.compose.animation.core.Animatable(if (enabled && scaleIn) .9f else 1f) }
    LaunchedEffect(enabled) {
        if (enabled) {
            kotlinx.coroutines.coroutineScope {
                launch { alpha.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
                if (scaleIn) launch { scale.animateTo(1f, tween(200, easing = FastOutSlowInEasing)) }
            }
        } else { alpha.snapTo(1f); scale.snapTo(1f) }
    }
    this.graphicsLayer { this.alpha = alpha.value; scaleX = scale.value; scaleY = scale.value }
}

/** Keeps an entry's first-appearance status across lazy disposal and configuration changes. */
@Composable
internal fun rememberListEntrances(keys: Collection<String>): MutableSet<String> {
    val seen = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.runtime.saveable.Saver<MutableSet<String>, ArrayList<String>>(
            save = { ArrayList(it) }, restore = { it.toMutableSet() })
    ) { mutableSetOf<String>() }
    SideEffect { seen.retainAll(keys.toSet()) }
    return seen
}

internal fun Modifier.listEntrance(seen: MutableSet<String>, key: String): Modifier = composed {
    val enabled = LocalAnimationsEnabled.current
    val first = remember(seen, key) { seen.add(key) }
    val progress = remember { androidx.compose.animation.core.Animatable(if (first && enabled) 0f else 1f) }
    LaunchedEffect(enabled) {
        if (enabled && first) progress.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        else progress.snapTo(1f)
    }
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    this.graphicsLayer { alpha = progress.value; translationY = (1f - progress.value) * offset }
}

internal fun Modifier.navigationEntrance(): Modifier = composed {
    val enabled = LocalAnimationsEnabled.current
    val progress = remember { androidx.compose.animation.core.Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(enabled) {
        if (enabled) progress.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) else progress.snapTo(1f)
    }
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toPx() }
    this.graphicsLayer { alpha = progress.value; translationX = (1f - progress.value) * offset }
}

@Composable
internal fun animatedChevron(expanded: Boolean): Float {
    val enabled = LocalAnimationsEnabled.current
    val angle by animateFloatAsState(if (expanded) 180f else 0f,
        tween(if (enabled) 150 else 0, easing = FastOutSlowInEasing), label = "Chevron")
    return angle
}
