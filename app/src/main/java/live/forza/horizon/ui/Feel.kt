package live.forza.horizon.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.VibratorManager
import live.forza.horizon.data.Prefs

/**
 * Touch feedback made of short, sharp motor pulses, each with its own strength. A phone whose motor
 * can't do them gets Android's standard clicks. Follows the switch in Settings and Android's own.
 */
object Feel {
    private var vibrator: android.os.Vibrator? = null
    private var fine = false
    private var last = 0L
    private val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun start(context: Context) {
        val v = context.getSystemService(VibratorManager::class.java).defaultVibrator
        fine = v.areAllPrimitivesSupported(
            Composition.PRIMITIVE_LOW_TICK, Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_QUICK_RISE,
        )
        vibrator = v.takeIf { it.hasVibrator() }
    }

    /** One notch of a dial. [strength] 0..1 lets a row of them grow or fade. */
    fun notch(strength: Float = .4f) = play(VibrationEffect.EFFECT_TICK, 18) {
        addPrimitive(Composition.PRIMITIVE_LOW_TICK, (.15f + strength * .7f).coerceIn(.1f, 1f))
    }

    /** A notch that matters, such as sunrise. */
    fun mark() = play(VibrationEffect.EFFECT_CLICK, 0) { addPrimitive(Composition.PRIMITIVE_CLICK, .55f) }

    /** A button. */
    fun tap() = play(VibrationEffect.EFFECT_TICK, 0) { addPrimitive(Composition.PRIMITIVE_TICK, .65f) }

    /** On is two quick steps up, off is one soft step. */
    fun switch(on: Boolean) = play(VibrationEffect.EFFECT_TICK, 0) {
        if (on) {
            addPrimitive(Composition.PRIMITIVE_TICK, .35f)
            addPrimitive(Composition.PRIMITIVE_CLICK, .50f, 45)
        } else addPrimitive(Composition.PRIMITIVE_TICK, .45f)
    }

    /** Something was picked up, or a pull went far enough. */
    fun grab() = play(VibrationEffect.EFFECT_CLICK, 0) {
        addPrimitive(Composition.PRIMITIVE_QUICK_RISE, .25f)
        addPrimitive(Composition.PRIMITIVE_CLICK, .75f)
    }

    /** A page or a card settles into place. */
    fun land() = play(VibrationEffect.EFFECT_CLICK, 0) {
        addPrimitive(Composition.PRIMITIVE_CLICK, .50f)
        addPrimitive(Composition.PRIMITIVE_LOW_TICK, .30f, 60)
    }

    private inline fun play(plain: Int, gap: Long, build: Composition.() -> Unit) {
        val v = vibrator ?: return
        if (!Prefs.vibrate) return
        // Notches closer than this blur into a buzz.
        val now = SystemClock.uptimeMillis()
        if (now - last < gap) return
        last = now
        v.vibrate(if (fine) VibrationEffect.startComposition().apply(build).compose() else VibrationEffect.createPredefined(plain), touch)
    }
}
