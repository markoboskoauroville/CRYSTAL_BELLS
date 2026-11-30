package com.mantra.crystalbells

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * SPLASH: the Resonance Group's logotype on its own off-white (the logo is dark grey on transparent), then the light
 * fades into the black of the instrument, which rises into view with its name. A tap skips it.
 */
@Composable
fun Splash(onDone: () -> Unit) {
    val c = LocalContext.current
    val logo = remember { runCatching { c.assets.open("brand/logo.png").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull() }
    val plate = remember { Animatable(1f) }
    val logoA = remember { Animatable(0f) }
    val inst = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        logoA.animateTo(1f, tween(700))
        delay(900)
        launch { logoA.animateTo(0f, tween(600)) }
        plate.animateTo(0f, tween(900))
        inst.animateTo(1f, tween(1100))
        delay(1300)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(com.mantra.theme.Space.VOID)
        .clickable(remember { MutableInteractionSource() }, null) { onDone() }) {
        Box(Modifier.fillMaxSize().alpha(inst.value), contentAlignment = Alignment.Center) {
            // the photo dissolves into space, as on PLAY (no frame)
            Image(Studio.photo, null, Modifier.fillMaxWidth().padding(24.dp).padding(top = ((1 - inst.value) * 40).dp)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.radialGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent,
                        center = Offset(size.width / 2, size.height * 0.42f), radius = size.width * 0.62f), blendMode = BlendMode.DstIn)
                }, contentScale = ContentScale.Fit)
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText("Crystal Bells", style = mono(24, SAND, true))
                BasicText("Euphony System · Alan Tower", style = mono(13, GREY))
            }
        }
        Box(Modifier.fillMaxSize().alpha(plate.value).background(PLATE), contentAlignment = Alignment.Center) {
            Column(Modifier.alpha(logoA.value), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (logo != null) Image(logo, "The Resonance Group", Modifier.fillMaxWidth(0.72f))
                else BasicText("resonance group", style = mono(26, Color(0xFF323232), true))
                Spacer(Modifier.height(18.dp))
                BasicText("are you listening?", style = mono(13, GOLD).copy(textAlign = TextAlign.Center))
            }
        }
    }
}
