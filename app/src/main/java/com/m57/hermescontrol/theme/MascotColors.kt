package com.m57.hermescontrol.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * One cat mascot's coat. The mascots are fixed illustrations rather than themed surfaces: each coat
 * carries its own outline so it reads on both the paper and the night background.
 */
@Immutable
internal data class CatCoat(
    val fur: Color,
    val line: Color,
    val ear: Color = fur,
    val earInner: Color = Color(0xFFFFCCD6),
    val muzzle: Color? = null,
    val stripes: Color? = null,
    val patch: Color? = null,
    val patchDark: Color? = null,
    val mask: Color? = null,
    val iris: Color? = null,
    val gold: Color? = null,
    val tail: Boolean = false,
)

internal val CatEye = Color(0xFF2B2233)
internal val CatNose = Color(0xFFEF7A93)
internal val CatBlush = Color(0x73FF8FA3)
internal val CatShine = Color(0xFFFFFFFF)
internal val CatSoftShine = Color(0x59FFFFFF)
internal val CatShade = Color(0x1A3B2A40)

// A soft ground shadow so the cat rests on the edge instead of floating.
internal val CatShadow = Color(0x24000000)

// The "thinking" sparkle that twinkles by the head while the bot works.
internal val CatSparkle = Color(0xFFF4C24E)

// The sound-wave arc that pulses by the ear while the bot listens.
internal val CatWave = Color(0xFF7AA5E6)

// The little "z" that drifts up while the bot is offline.
internal val CatZ = Color(0xFF8A90A0)

/** Index 0 is the winged Hermes cat, kept for the default bot; the rest are shared out between bots. */
internal val CatCoats =
    listOf(
        // Hermes: cream, with gold wings and the three gold dots of the Hermes mark.
        CatCoat(fur = Color(0xFFFFF8EE), line = Color(0xFFC9AE84), gold = Color(0xFFF2B937)),
        // Ginger tabby
        CatCoat(
            fur = Color(0xFFFFB66E),
            line = Color(0xFFD27B33),
            earInner = Color(0xFFFFD6C4),
            muzzle = Color(0xFFFFEBD6),
            stripes = Color(0xFFE5843A),
            tail = true,
        ),
        // Tuxedo: lifted a touch so the dark fur keeps its shape on the near-black night paper.
        CatCoat(
            fur = Color(0xFF4A4356),
            line = Color(0xFF857C95),
            earInner = Color(0xFFF2A7B8),
            muzzle = Color(0xFFFFFAF3),
            iris = Color(0xFFF7CB4D),
        ),
        // Blue grey
        CatCoat(fur = Color(0xFFB9C4D3), line = Color(0xFF8391A6), muzzle = Color(0xFFF1F4F8)),
        // Calico
        CatCoat(
            fur = Color(0xFFFFF6EA),
            line = Color(0xFFC7AE92),
            patch = Color(0xFFF7A85C),
            patchDark = Color(0xFF5C4C46),
        ),
        // Siamese
        CatCoat(
            fur = Color(0xFFF7E8D4),
            line = Color(0xFFC6A586),
            ear = Color(0xFF7D5946),
            earInner = Color(0xFFC48E84),
            mask = Color(0xFFC9A086),
            iris = Color(0xFF5B90E2),
        ),
        // Strawberry
        CatCoat(
            fur = Color(0xFFFFC6D8),
            line = Color(0xFFE184A4),
            earInner = Color(0xFFFFF0F5),
            muzzle = Color(0xFFFFF0F5),
        ),
        // Mint tabby
        CatCoat(
            fur = Color(0xFFAEE7D3),
            line = Color(0xFF5DB397),
            muzzle = Color(0xFFEFFBF6),
            stripes = Color(0xFF7FCFB4),
            tail = true,
        ),
        // Lavender
        CatCoat(fur = Color(0xFFD9CAF7), line = Color(0xFF9D87D6), muzzle = Color(0xFFF6F1FF)),
        // Brown tabby
        CatCoat(
            fur = Color(0xFFCB9E74),
            line = Color(0xFF936843),
            earInner = Color(0xFFF2C3B6),
            muzzle = Color(0xFFF6E6D3),
            stripes = Color(0xFF8E6340),
            iris = Color(0xFF8DC05A),
            tail = true,
        ),
    )
