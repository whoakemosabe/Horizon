package live.forza.horizon.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.VibratorManager
import live.forza.horizon.data.Prefs

/**
 * Touch feedback made only of the two shortest pulses a motor has: tick and click. No rises, no soft
 * tails: each one starts at full force and stops at once. Follows the switch in Settings and Android's own.
 */
object Feel {
    private var vibrator: android.os.Vibrator? = null
    private var fine = false
    private var last = 0L
    private val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun start(context: Context) {
        val v = context.getSystemService(VibratorManager::class.java).defaultVibrator
        fine = v.areAllPrimitivesSupported(Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_CLICK)
        vibrator = v.takeIf { it.hasVibrator() }
    }

    /** One notch of a dial. [strength] 0..1 lets a row of them grow or fade. */
    fun notch(strength: Float = .4f) = play(VibrationEffect.EFFECT_TICK, 24) {
        addPrimitive(Composition.PRIMITIVE_TICK, (.30f + strength * .70f).coerceIn(.3f, 1f))
    }

    /** A notch that matters, such as sunrise or now. */
    fun mark() = play(VibrationEffect.EFFECT_CLICK, 0) { addPrimitive(Composition.PRIMITIVE_CLICK, .85f) }

    /** A button. */
    fun tap() = play(VibrationEffect.EFFECT_TICK, 0) { addPrimitive(Composition.PRIMITIVE_TICK, 1f) }

    /** On is a quick tick-click, like a real switch. Off is one tick. */
    fun switch(on: Boolean) = play(if (on) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK, 0) {
        if (on) {
            addPrimitive(Composition.PRIMITIVE_TICK, .55f)
            addPrimitive(Composition.PRIMITIVE_CLICK, .85f, 22)
        } else addPrimitive(Composition.PRIMITIVE_TICK, .8f)
    }

    /** Something was picked up, or a pull went far enough. */
    fun grab() = play(VibrationEffect.EFFECT_HEAVY_CLICK, 0) { addPrimitive(Composition.PRIMITIVE_CLICK, 1f) }

    /** A page or a card settles into place. */
    fun land() = play(VibrationEffect.EFFECT_CLICK, 0) { addPrimitive(Composition.PRIMITIVE_CLICK, .65f) }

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
