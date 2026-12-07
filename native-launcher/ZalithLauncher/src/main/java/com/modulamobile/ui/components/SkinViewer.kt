package com.modulamobile.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import com.movtery.zalithlauncher.setting.AllSettings

@Composable
fun SkinViewer(
    username: String,
    uuid: String? = null,
    animation: String = "standing",
    modifier: Modifier = Modifier
) {
    val customSkinUrl = AllSettings.customSkinUrl.state
    
    // Construct the projection URL
    // If there's a custom skin URL, we can't project it via mc-heads automatically since mc-heads requires it to be on Mojang's servers.
    // However, if we just want to display the custom skin texture for now, or fallback to default steve body.
    // Wait, mc-heads body projection only works for actual usernames/UUIDs!
    // So if there's a custom skin URL, we just show the raw skin for now or use the default projection.
    
    val imageUrl = "https://mc-heads.net/body/${uuid ?: username}/280"

    val performanceMode = com.modulamobile.ui.state.LocalPerformanceMode.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> isResumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> isResumed = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val shouldAnimate = !performanceMode && animation != "standing" && isResumed

    val animBob = if (shouldAnimate) {
        val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skinAnim")
        val value by infiniteTransition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    durationMillis = if (animation == "running") 260 else 520,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "skinBob"
        )
        value
    } else {
        0f
    }
    val bobDp = when {
        !shouldAnimate -> 0f
        animation == "running" -> animBob * 12f
        animation == "walking" -> animBob * 6f
        else -> 0f
    }
    val tiltDeg = when {
        !shouldAnimate -> 0f
        animation == "running" -> animBob * 6f
        animation == "walking" -> animBob * 3f
        else -> 0f
    }

    Box(
        modifier = modifier
            .background(Color(0xFF0C0C16))
            .border(0.8.dp, Color(0x59FFD700), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = imageUrl,
            contentDescription = "3D Skin Projection",
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .graphicsLayer {
                    translationY = bobDp
                    rotationZ = tiltDeg
                },
            contentScale = ContentScale.Fit,
            loading = {
                val performanceMode = com.modulamobile.ui.state.LocalPerformanceMode.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> isResumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> isResumed = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val shouldAnimate = !performanceMode && animation != "standing" && isResumed

    val animBob = if (shouldAnimate) {
        val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skinAnim")
        val value by infiniteTransition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    durationMillis = if (animation == "running") 260 else 520,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "skinBob"
        )
        value
    } else {
        0f
    }
    val bobDp = when {
        !shouldAnimate -> 0f
        animation == "running" -> animBob * 12f
        animation == "walking" -> animBob * 6f
        else -> 0f
    }
    val tiltDeg = when {
        !shouldAnimate -> 0f
        animation == "running" -> animBob * 6f
        animation == "walking" -> animBob * 3f
        else -> 0f
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = Color(0xFFFFD700),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(32.dp)
                    )
                }
            },
            error = {
                // Fallback to steve
                AsyncImage(
                    model = "https://mc-heads.net/body/steve/280",
                    contentDescription = "Default Steve",
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    contentScale = ContentScale.Fit
                )
            }
        )

        // Show username watermark
        Text(
            text = username,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = Color(0x66FFFFFF)
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        )
    }
}

