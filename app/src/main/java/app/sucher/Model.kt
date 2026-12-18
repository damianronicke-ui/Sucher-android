package app.sucher

import android.graphics.Color

val Z3 = floatArrayOf(0f, 0f, 0f)

/** A colour look: tone curve, white balance, split toning and texture. */
class Look(
    val id: String,
    val name: String,
    val exp: Float = 0f,
    val con: Float = 0f,
    val warm: Float = 0f,
    val sat: Float = 1f,
    val fade: Float = 0f,
    val shT: FloatArray = Z3,
    val hiT: FloatArray = Z3,
    val glow: Float = 0f,
    val vig: Float = 0f,
    val grain: Float = 0f,
    val bw: Boolean = false
)

/** A picture frame; b = border top, right, bottom, left as a share of the shorter image side. */
class FrameStyle(val id: String, val name: String, val color: Int, val b: FloatArray)

val LOOKS = listOf(
    Look("klar", "Klar"),
    Look("hafen", "Hafen", warm = -0.25f, con = 0.12f, sat = 0.92f, fade = 0.08f,
        shT = floatArrayOf(-0.02f, 0.015f, 0.05f), hiT = floatArrayOf(0.015f, 0.01f, -0.01f)),
    Look("daemmerung", "Dämmerung", exp = -0.08f, warm = 0.35f, con = 0.08f, sat = 0.86f, fade = 0.22f,
        shT = floatArrayOf(0.04f, -0.01f, 0.05f), hiT = floatArrayOf(0.06f, 0.02f, -0.04f), glow = 0.22f, vig = 0.2f),
    Look("presse", "Presse", bw = true, con = 0.35f, grain = 0.4f, vig = 0.25f, fade = 0.04f),
    Look("album", "Album", fade = 0.42f, sat = 0.8f, warm = 0.15f, con = 0.05f,
        shT = floatArrayOf(-0.01f, 0.03f, 0.02f), hiT = floatArrayOf(0.05f, 0.03f, -0.03f), grain = 0.25f),
    Look("sommer", "Sommer", exp = 0.08f, warm = 0.25f, sat = 1.22f, con = 0.14f, hiT = floatArrayOf(0.03f, 0.02f, 0f)),
    Look("kino", "Kino", con = 0.2f, sat = 1.05f,
        shT = floatArrayOf(-0.04f, 0.02f, 0.06f), hiT = floatArrayOf(0.07f, 0.02f, -0.05f), vig = 0.15f),
    Look("nord", "Nord", exp = 0.08f, warm = -0.15f, sat = 0.62f, fade = 0.2f, con = -0.04f),
    Look("silber", "Silber", bw = true, fade = 0.25f, con = -0.05f, grain = 0.15f)
)

val FRAMES = listOf(
    FrameStyle("ohne", "Ohne", Color.BLACK, floatArrayOf(0f, 0f, 0f, 0f)),
    FrameStyle("weiss", "Weiß", 0xFFF8F7F3.toInt(), floatArrayOf(0.04f, 0.04f, 0.04f, 0.04f)),
    FrameStyle("sofort", "Sofortbild", 0xFFF2EEE5.toInt(), floatArrayOf(0.06f, 0.06f, 0.24f, 0.06f)),
    FrameStyle("galerie", "Galerie", Color.WHITE, floatArrayOf(0.14f, 0.14f, 0.14f, 0.14f)),
    FrameStyle("schwarz", "Schwarz", 0xFF0D0D0D.toInt(), floatArrayOf(0.04f, 0.04f, 0.04f, 0.04f))
)

/** Adjustments: exp, con, hi, sh, sat, warm, fade, vig (slider values -100..100, fade 0..100). */
val ADJ = listOf(
    "exp" to "Belichtung", "con" to "Kontrast", "hi" to "Lichter", "sh" to "Tiefen",
    "sat" to "Sättigung", "warm" to "Wärme", "fade" to "Verblassen", "vig" to "Vignette"
)

/** Effects: grain, glow, leak (0..100). */
val FX = listOf("grain" to "Körnung", "glow" to "Glühen", "leak" to "Lichtleck")

class EditState(
    var look: String = "klar",
    val adj: IntArray = IntArray(ADJ.size),
    val fx: IntArray = IntArray(FX.size),
    var date: Boolean = false,
    var frame: String = "weiss"
) {
    fun copy(): EditState = EditState(look, adj.copyOf(), fx.copyOf(), date, frame)
    fun key(): String = "$look|${adj.joinToString(",")}|${fx.joinToString(",")}|$date|$frame"
    fun assign(o: EditState) {
        look = o.look
        o.adj.copyInto(adj)
        o.fx.copyInto(fx)
        date = o.date
        frame = o.frame
    }
}

class Params(
    val bw: Boolean,
    val exp: Float,
    val con: Float,
    val hi: Float,
    val sh: Float,
    val warm: Float,
    val fade: Float,
    val sat: Float,
    val shT: FloatArray,
    val hiT: FloatArray,
    val vig: Float,
    val grain: Float,
    val glow: Float,
    val leak: Float,
    val date: Boolean
)

fun lookById(id: String): Look = LOOKS.firstOrNull { it.id == id } ?: LOOKS[0]

fun frameById(id: String): FrameStyle = FRAMES.firstOrNull { it.id == id } ?: FRAMES[0]

/** Combines a look with the user's adjustments. plain = the look alone (for thumbnails). */
fun params(s: EditState, lookId: String = s.look, plain: Boolean = false): Params {
    val l = lookById(lookId)
    val a = if (plain) IntArray(ADJ.size) else s.adj
    val f = if (plain) IntArray(FX.size) else s.fx
    return Params(
        bw = l.bw,
        exp = l.exp + a[0] / 100f,
        con = l.con + a[1] / 200f,
        hi = a[2] / 100f,
        sh = a[3] / 100f,
        warm = l.warm + a[5] / 100f * 0.6f,
        fade = (l.fade + a[6] / 100f).coerceIn(0f, 1f),
        sat = l.sat * (1f + a[4] / 100f),
        shT = l.shT,
        hiT = l.hiT,
        vig = l.vig + a[7] / 100f,
        grain = (l.grain + f[0] / 100f).coerceIn(0f, 1.5f),
        glow = l.glow + f[1] / 100f * 1.2f,
        leak = f[2] / 100f,
        date = if (plain) false else s.date
    )
}
