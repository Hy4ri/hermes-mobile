package com.m57.hermescontrol.ui.chat

import android.animation.ValueAnimator
import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.theme.CatBlush
import com.m57.hermescontrol.theme.CatCoat
import com.m57.hermescontrol.theme.CatCoats
import com.m57.hermescontrol.theme.CatEye
import com.m57.hermescontrol.theme.CatNose
import com.m57.hermescontrol.theme.CatShade
import com.m57.hermescontrol.theme.CatShadow
import com.m57.hermescontrol.theme.CatShine
import com.m57.hermescontrol.theme.CatSoftShine
import com.m57.hermescontrol.theme.CatSparkle
import com.m57.hermescontrol.theme.CatWave
import com.m57.hermescontrol.theme.CatZ
import com.m57.hermescontrol.theme.MessengerTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

internal enum class MascotState(
    val cycle: Int,
) {
    Still(0),
    Idle(6000),
    Working(1400),
    Listening(2200),
    Offline(3000),
    Happy(1600),
}

/** The winged cat that belongs to the default bot. */
internal const val HERMES_CAT = 0

/** Cats shared out between the other bots. */
internal val CAT_COUNT = CatCoats.size - 1

/** The cat a bot would like: fixed per profile name, moved along by the local shuffle [variant]. */
internal fun preferredCat(
    profile: String,
    variant: Int,
): Int =
    if (profile ==
        AuthManager.DEFAULT_PROFILE_ID
    ) {
        HERMES_CAT
    } else {
        1 + (profile.hashCode() + variant).mod(CAT_COUNT)
    }

/**
 * Gives each bot its preferred cat unless another bot already has it, in which case it takes the next
 * free one. Bots are settled in name order so the result doesn't depend on how the list is sorted,
 * and a bot only shares a cat once every cat is taken.
 */
internal fun assignCats(variants: Map<String, Int>): Map<String, Int> {
    val taken = mutableSetOf<Int>()
    return variants.keys.sorted().associateWith { profile ->
        val preferred = preferredCat(profile, variants.getValue(profile))
        if (preferred == HERMES_CAT) return@associateWith HERMES_CAT
        val cat =
            (0 until CAT_COUNT)
                .map { 1 + (preferred - 1 + it).mod(CAT_COUNT) }
                .firstOrNull { it !in taken } ?: preferred
        cat.also { taken += it }
    }
}

/**
 * The cat a new bot gets when its name gives [profile] and Shuffle was pressed [shuffles] times: its
 * preferred cat if free, then the free cats in turn. Returns the cat and the shuffle offset to store
 * so the list shows the same cat once the bot exists.
 */
internal fun newBotCat(
    profile: String,
    shuffles: Int,
    taken: Collection<Int>,
): Pair<Int, Int> {
    val preferred = preferredCat(profile, 0)
    if (preferred == HERMES_CAT) return HERMES_CAT to 0
    val all = (1..CAT_COUNT).toList()
    val free = all.filter { it !in taken }.ifEmpty { all }
    val start = (0 until CAT_COUNT).map { 1 + (preferred - 1 + it).mod(CAT_COUNT) }.first { it in free }
    val cat = free[(free.indexOf(start) + shuffles).mod(free.size)]
    return cat to (cat - preferred).mod(CAT_COUNT)
}

/** Precomputed paths on a 100-unit square, so drawing a frame allocates nothing. */
private class CatArt(
    val coat: CatCoat,
) {
    val hermes = coat.gold != null
    val head = Path().apply { addOval(Rect(10f, 28f, 90f, 88f)) }
    val earLeft = ear(mirror = false, inner = false)
    val earRight = ear(mirror = true, inner = false)
    val innerLeft = ear(mirror = false, inner = true)
    val innerRight = ear(mirror = true, inner = true)
    val mouth =
        Path().apply {
            moveTo(50f, 69.5f)
            quadraticTo(48.6f, 74.2f, 45f, 72.4f)
            moveTo(50f, 69.5f)
            quadraticTo(51.4f, 74.2f, 55f, 72.4f)
        }
    val nose =
        Path().apply {
            moveTo(46.6f, 65.6f)
            quadraticTo(50f, 64.4f, 53.4f, 65.6f)
            quadraticTo(51.4f, 69.6f, 50f, 69.6f)
            quadraticTo(48.6f, 69.6f, 46.6f, 65.6f)
            close()
        }
    val closedEyes =
        Path().apply {
            moveTo(29.5f, 60f)
            quadraticTo(35f, 65f, 40.5f, 60f)
            moveTo(59.5f, 60f)
            quadraticTo(65f, 65f, 70.5f, 60f)
        }

    // Happy eyes: two little upward "^^" domes.
    val happyEyes =
        Path().apply {
            moveTo(28f, 62f)
            quadraticTo(35f, 53f, 42f, 62f)
            moveTo(58f, 62f)
            quadraticTo(65f, 53f, 72f, 62f)
        }
    val whiskers =
        Path().apply {
            moveTo(4f, 62f)
            lineTo(16f, 64.5f)
            moveTo(4f, 70f)
            lineTo(16f, 69f)
            moveTo(96f, 62f)
            lineTo(84f, 64.5f)
            moveTo(96f, 70f)
            lineTo(84f, 69f)
        }
    val stripes =
        Path().apply {
            addRoundRect(roundRect(48.4f, 28f, 51.6f, 40f))
            addRoundRect(roundRect(41.5f, 29.5f, 44.5f, 37.5f))
            addRoundRect(roundRect(55.5f, 29.5f, 58.5f, 37.5f))
            addRoundRect(roundRect(8f, 54f, 19f, 57f))
            addRoundRect(roundRect(8f, 60f, 17f, 63f))
            addRoundRect(roundRect(81f, 54f, 92f, 57f))
            addRoundRect(roundRect(83f, 60f, 92f, 63f))
        }
    val toes =
        Path().apply {
            for (x in floatArrayOf(7f, 11f)) {
                moveTo(x, 88f)
                lineTo(x, 91f)
            }
        }

    // A four-point sparkle centred on the origin, drawn beside the head while the bot works.
    val sparkle =
        Path().apply {
            moveTo(0f, -5.5f)
            quadraticTo(1.1f, -1.1f, 5.5f, 0f)
            quadraticTo(1.1f, 1.1f, 0f, 5.5f)
            quadraticTo(-1.1f, 1.1f, -5.5f, 0f)
            quadraticTo(-1.1f, -1.1f, 0f, -5.5f)
            close()
        }

    // A little "z" glyph, drawn from its top-left corner.
    val zGlyph =
        Path().apply {
            moveTo(0f, 0f)
            lineTo(7f, 0f)
            lineTo(0f, 11f)
            lineTo(7f, 11f)
        }

    // A tail curled around the paw on a few coats.
    val tail = if (coat.tail) tailCurl() else null
    val outline = Stroke(width = 2.4f, cap = StrokeCap.Round)
    val fine = Stroke(width = 1.6f, cap = StrokeCap.Round)
    val hair = Stroke(width = 1.1f, cap = StrokeCap.Round)
    val eyelid = Stroke(width = 2.2f, cap = StrokeCap.Round)
    val tailStroke = Stroke(width = 8.5f, cap = StrokeCap.Round)
    val tailLine = Stroke(width = 1.6f, cap = StrokeCap.Round)
    val zStroke = Stroke(width = 2.2f, cap = StrokeCap.Round)
    val waveStroke = Stroke(width = 1.5f, cap = StrokeCap.Round)

    private fun roundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) = RoundRect(left, top, right, bottom, CornerRadius((right - left).coerceAtMost(bottom - top) / 2f))

    private fun ear(
        mirror: Boolean,
        inner: Boolean,
    ): Path {
        fun x(v: Float) = if (mirror) 100f - v else v
        return Path().apply {
            if (inner) {
                moveTo(x(21f), 41f)
                lineTo(x(22.5f), 23f)
                quadraticTo(x(23.5f), 19.5f, x(27f), 21.5f)
                lineTo(x(37f), 31f)
            } else {
                moveTo(x(13f), 50f)
                lineTo(x(16.5f), 17f)
                quadraticTo(x(18f), 10f, x(25f), 14f)
                lineTo(x(45f), 31f)
            }
            close()
        }
    }

    private fun tailCurl(): Path =
        Path().apply {
            moveTo(22f, 74f)
            cubicTo(4f, 80f, 3f, 96f, 20f, 96f)
            cubicTo(30f, 96f, 33f, 90f, 28f, 87f)
        }
}

/**
 * A bot's cat. [cat] comes from [assignCats] or [newBotCat]. Idle cats breathe and blink, working
 * cats tap their paws and twinkle, listening cats prick their ears, and offline cats doze under a
 * drifting "z". Nothing moves when animations are off or the screen isn't in front. [phaseOverride]
 * pins the loop to one phase, for previews only.
 */
@Composable
internal fun PhoneMascot(
    cat: Int,
    name: String,
    state: MascotState,
    modifier: Modifier,
    phaseOverride: Float? = null,
) {
    val art = remember(cat) { CatArt(CatCoats[cat.mod(CatCoats.size)]) }
    val seed = remember(cat, name) { phaseSeed(cat, name) }
    val blink = remember(cat, name) { blinkTimes(cat, name) }
    val resumed =
        LocalLifecycleOwner.current.lifecycle
            .currentStateAsState()
            .value == Lifecycle.State.RESUMED
    val animating = state.cycle > 0 && resumed && ValueAnimator.areAnimatorsEnabled()
    val phase =
        if (animating) {
            rememberInfiniteTransition(label = "cat").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(tween(state.cycle, easing = LinearEasing), RepeatMode.Restart),
                label = "cat phase",
            )
        } else {
            null
        }
    Canvas(
        modifier
            .alpha(if (state == MascotState.Offline) 0.55f else 1f)
            .semantics { contentDescription = name },
    ) {
        val p = phaseOverride ?: ((phase?.value ?: 0f) + seed) % 1f
        val wave = sin(p * 2f * PI.toFloat())
        val unit = size.minDimension / 100f
        val bob =
            when (state) {
                MascotState.Idle -> sin(p * 4f * PI.toFloat()) * 0.9f
                MascotState.Happy -> -abs(wave) * 2.4f
                else -> 0f
            }
        translate((size.width - 100f * unit) / 2f, (size.height - 100f * unit) / 2f + bob * unit) {
            scale(unit, unit, pivot = Offset.Zero) {
                val tilt =
                    when (state) {
                        MascotState.Listening -> 5f + wave * 1.5f
                        MascotState.Working -> wave * 1.2f
                        MascotState.Idle -> spike(p, 0.2f, 0.08f) * 2.4f
                        else -> 0f
                    }
                rotate(tilt, pivot = Offset(50f, 70f)) {
                    // The Hermes cat sits a little smaller so its wings fit inside the square.
                    val fit = if (art.hermes) 0.86f else 1f
                    scale(fit, fit, pivot = Offset(50f, 58f)) { drawCat(art, state, p, wave, blink) }
                }
            }
        }
    }
}

/** A short bump inside a looping phase: 1 at [at], falling to 0 over [width] either side. */
private fun spike(
    p: Float,
    at: Float,
    width: Float,
) = (1f - abs(p - at) / width).coerceAtLeast(0f)

/** A stable per-bot seed so cats in a list don't blink or breathe in unison. */
private fun mascotSeed(
    cat: Int,
    name: String,
): Long = cat.toLong() * 0x9E3779B1L xor name.hashCode().toLong() * 0x5DEECE66DL

private fun phaseSeed(
    cat: Int,
    name: String,
): Float = ((mascotSeed(cat, name).ushr(11) and 0xFFFF) / 65536f)

/** Two or three blink times per idle loop, irregular but with a minimum gap so they stay calm. */
private fun blinkTimes(
    cat: Int,
    name: String,
): FloatArray {
    val random = Random(mascotSeed(cat, name) xor 0x123456789L)
    val count = 2 + random.nextInt(2)
    // One blink in each equal slot of the loop, placed randomly inside it. Slots keep blinks apart without
    // retrying, so no seed can stall here (a retry loop could spin forever once an early blink fell late).
    val slot = 0.76f / count
    return FloatArray(count) { 0.12f + slot * it + slot * (0.1f + random.nextFloat() * 0.6f) }
}

private fun DrawScope.drawCat(
    art: CatArt,
    state: MascotState,
    p: Float,
    wave: Float,
    blink: FloatArray,
) {
    val coat = art.coat
    // A soft ground shadow so the cat rests on the edge instead of floating.
    drawOval(CatShadow, Offset(15f, 84f), Size(70f, 13f))

    // Ears: a twitch now and then while idle, pricked and turned out while listening.
    val twitch = if (state == MascotState.Idle) spike(p, 0.55f, 0.04f) * 9f else 0f
    val perk = if (state == MascotState.Listening) 7f + wave * 2f else 0f
    if (art.hermes) drawWings(art, if (state == MascotState.Working) wave else 0f)
    rotate(-perk - twitch, pivot = Offset(28f, 38f)) { drawEar(art, art.earLeft, art.innerLeft, left = true) }
    rotate(perk, pivot = Offset(72f, 38f)) { drawEar(art, art.earRight, art.innerRight, left = false) }

    drawPath(art.head, coat.fur)
    clipPath(art.head) {
        coat.patch?.let { drawOval(it, Offset(2f, 18f), Size(38f, 34f)) }
        coat.patchDark?.let { drawOval(it, Offset(66f, 26f), Size(30f, 24f)) }
        coat.stripes?.let { drawPath(art.stripes, it) }
        coat.muzzle?.let { drawOval(it, Offset(32f, 61f), Size(36f, 26f)) }
        coat.mask?.let { drawOval(it, Offset(35f, 61f), Size(30f, 22f)) }
        drawOval(CatShade, Offset(6f, 72f), Size(88f, 30f))
        drawOval(CatSoftShine, Offset(25f, 33f), Size(18f, 8f))
    }
    drawPath(art.head, coat.line, style = art.outline)
    coat.gold?.let {
        drawCircle(it, 2.1f, Offset(50f, 33.5f))
        drawCircle(it, 2.1f, Offset(45.2f, 38.5f))
        drawCircle(it, 2.1f, Offset(54.8f, 38.5f))
    }

    // A tail curled around the paw on a few coats, tucked behind the paws.
    art.tail?.let { tail ->
        drawPath(tail, coat.fur, style = art.tailStroke)
        drawPath(tail, coat.line, style = art.tailLine)
    }

    drawPath(art.whiskers, coat.line, alpha = 0.55f, style = art.hair)
    drawOval(CatBlush, Offset(18f, 66f), Size(13f, 6.5f))
    drawOval(CatBlush, Offset(69f, 66f), Size(13f, 6.5f))
    drawEyes(art, state, p, blink)
    drawPath(art.nose, CatNose)
    drawPath(art.mouth, CatEye, style = art.fine)

    // Paws resting on the edge; they take turns tapping while the bot works.
    val tap = if (state == MascotState.Working) 2.8f else 0f
    drawPaw(art, 29f, -tap * wave.coerceAtLeast(0f))
    drawPaw(art, 53f, tap * wave.coerceAtMost(0f))

    when (state) {
        MascotState.Working -> drawSparkles(art, wave)
        MascotState.Listening -> drawSoundWave(art, wave)
        MascotState.Offline -> drawZs(art, p)
        else -> Unit
    }
}

private fun DrawScope.drawEar(
    art: CatArt,
    ear: Path,
    inner: Path,
    left: Boolean,
) {
    val coat = art.coat
    drawPath(ear, if (left) coat.patch ?: coat.ear else coat.ear)
    drawPath(inner, coat.earInner)
    drawPath(ear, coat.line, style = art.outline)
}

private fun DrawScope.drawWings(
    art: CatArt,
    flap: Float,
) {
    val gold = art.coat.gold ?: return
    for (side in 0..1) {
        val mirror = side == 1
        val anchor = Offset(if (mirror) 84f else 16f, 50f)
        // Three feathers fanning out and up from the side of the head, like a messenger's winged cap.
        for (i in 0..2) {
            val angle = (14f + i * 24f + flap * 12f) * if (mirror) -1f else 1f
            rotate(angle, pivot = anchor) {
                val length = 24f - i * 4f
                val topLeft = Offset(if (mirror) anchor.x - 2f else anchor.x - length + 2f, anchor.y - 4f)
                drawOval(gold, topLeft, Size(length, 8f))
                drawOval(art.coat.line, topLeft, Size(length, 8f), style = art.fine)
            }
        }
    }
}

private fun DrawScope.drawEyes(
    art: CatArt,
    state: MascotState,
    p: Float,
    blink: FloatArray,
) {
    if (state == MascotState.Offline) {
        drawPath(art.closedEyes, CatEye, style = art.eyelid)
        return
    }
    if (state == MascotState.Happy) {
        drawPath(art.happyEyes, CatEye, style = art.eyelid)
        return
    }
    val open =
        when (state) {
            MascotState.Idle -> 1f - blink.maxOf { spike(p, it, 0.03f) }
            else -> 1f
        }
    if (open < 0.3f) {
        drawPath(art.closedEyes, CatEye, style = art.eyelid)
        return
    }
    val wide = if (state == MascotState.Listening) 1.12f else 1f
    // Working cats look down at what they're typing.
    val look = if (state == MascotState.Working) 1.6f else 0f
    for (cx in floatArrayOf(35f, 65f)) {
        val w = 14f * wide
        val h = 16f * wide * open
        val top = 60.5f + look - h / 2f
        val iris = art.coat.iris
        if (iris != null) {
            drawOval(iris, Offset(cx - w / 2f, top), Size(w, h))
            drawOval(CatEye, Offset(cx - w * 0.22f, top + h * 0.08f), Size(w * 0.44f, h * 0.84f))
        } else {
            drawOval(CatEye, Offset(cx - w / 2f, top), Size(w, h))
        }
        drawCircle(CatShine, 2.7f * wide, Offset(cx + 2.4f, top + h * 0.3f))
        drawCircle(CatShine, 1.3f * wide, Offset(cx - 2.8f, top + h * 0.72f))
    }
}

private fun DrawScope.drawPaw(
    art: CatArt,
    left: Float,
    lift: Float,
) {
    val coat = art.coat
    val color = coat.muzzle ?: coat.fur
    translate(left, lift) {
        drawOval(color, Offset(0f, 80f), Size(18f, 13f))
        drawOval(coat.line, Offset(0f, 80f), Size(18f, 13f), style = art.outline)
        drawPath(art.toes, coat.line, style = art.hair)
    }
}

private fun DrawScope.drawSparkles(
    art: CatArt,
    wave: Float,
) {
    val twinkle = 0.4f + 0.6f * (0.5f + 0.5f * wave)
    translate(80f, 24f) {
        rotate(18f * wave, pivot = Offset.Zero) { drawPath(art.sparkle, CatSparkle, alpha = twinkle) }
    }
    translate(16f, 20f) {
        rotate(-18f * wave, pivot = Offset.Zero) { drawPath(art.sparkle, CatSparkle, alpha = 1f - twinkle) }
    }
}

private fun DrawScope.drawSoundWave(
    art: CatArt,
    wave: Float,
) {
    val pulse = 0.5f + 0.5f * wave
    drawArc(
        CatWave,
        startAngle = -50f,
        sweepAngle = 100f,
        useCenter = false,
        topLeft = Offset(72f, 6f),
        size = Size(20f, 20f),
        alpha = 0.25f + 0.55f * pulse,
        style = art.waveStroke,
    )
    drawArc(
        CatWave,
        startAngle = -50f,
        sweepAngle = 100f,
        useCenter = false,
        topLeft = Offset(77f, 11f),
        size = Size(13f, 13f),
        alpha = 0.25f + 0.55f * (1f - pulse),
        style = art.waveStroke,
    )
}

private fun DrawScope.drawZs(
    art: CatArt,
    p: Float,
) {
    // Two "z"s half a loop apart so one is always drifting up while the other fades in.
    for (k in 0..1) {
        val t = (p + k * 0.5f) % 1f
        val alpha = (1f - t) * (if (k == 0) 0.6f else 0.45f)
        val x = 62f + k * 12f + 3f * sin((p + k * 0.5f) * 2f * PI.toFloat())
        val y = 34f - t * 22f
        val s = if (k == 0) 1f else 0.72f
        translate(x, y) {
            scale(s, s, pivot = Offset.Zero) {
                drawPath(art.zGlyph, CatZ, alpha = alpha, style = art.zStroke)
            }
        }
    }
}

@Preview(name = "Day", widthDp = 440, heightDp = 980)
@Preview(name = "Night", widthDp = 440, heightDp = 980, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MascotsPreview() {
    MessengerTheme {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val states =
                    listOf(
                        MascotState.Still,
                        MascotState.Working,
                        MascotState.Listening,
                        MascotState.Offline,
                        MascotState.Happy,
                    )
                Row(Modifier.fillMaxWidth()) {
                    states.forEach { Text(it.name, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall) }
                }
                for (cat in CatCoats.indices) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        states.forEach { state ->
                            Column(Modifier.weight(1f)) { PhoneMascot(cat, "Cat $cat", state, Modifier.size(64.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Day", widthDp = 460, heightDp = 900)
@Preview(name = "Night", widthDp = 460, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MascotSizePreview() {
    MessengerTheme {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (size in intArrayOf(28, 56, 120)) {
                    Text("$size dp", style = MaterialTheme.typography.labelSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val columns = if (size == 120) 3 else 5
                        val rows =
                            listOf(
                                Triple("still", MascotState.Still, 0f),
                                Triple("blink", MascotState.Idle, blinkTimes(0, "blink").first()),
                                Triple("work", MascotState.Working, 0.35f),
                                Triple("listen", MascotState.Listening, 0.5f),
                                Triple("sleep", MascotState.Offline, 0.4f),
                                Triple("happy", MascotState.Happy, 0.25f),
                            )
                        for (i in 0 until columns) {
                            val (label, state, phase) = rows[i]
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                PhoneMascot(0, label, state, Modifier.size(size.dp), phaseOverride = phase)
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
