package live.forza.horizon.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.VibratorManager
import live.forza.horizon.data.Prefs

/**
 * Touch feedback made of one thing only: the shortest pulse the motor has, once per event. What an event
 * means is only in how strong it is, and even the strongest is well below full force. Where the motor has no
 * short pulse of its own, or a slow one, a few milliseconds of plain vibration do the same.
 */
object Feel {
    private var vibrator: android.os.Vibrator? = null
    private var tick = false
    private var levels = false
    private var last = 0L
    private val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun start(context: Context) {
        val v = context.getSystemService(VibratorManager::class.java).defaultVibrator
        levels = v.hasAmplitudeControl()
        tick = v.areAllPrimitivesSupported(Composition.PRIMITIVE_TICK) &&
            (!levels || v.getPrimitiveDurations(Composition.PRIMITIVE_TICK)[0] <= 15)
        vibrator = v.takeIf { it.hasVibrator() }
    }

    /** One notch of a dial. [strength] 0..1 lets a row of them grow or fade. */
    fun notch(strength: Float = .4f) = pulse(.12f + strength.coerceIn(0f, 1f) * .26f, 34)

    /** A notch that matters, such as sunrise or now. */
    fun mark() = pulse(.62f)

    /** A button. */
    fun tap() = pulse(.40f)

    fun switch(on: Boolean) = pulse(if (on) .55f else .32f)

    /** Something was picked up, or a pull went far enough. */
    fun grab() = pulse(.68f)

    /** A page or a card settles into place. */
    fun land() = pulse(.42f)

    private fun pulse(force: Float, gap: Long = 0) {
        val v = vibrator ?: return
        if (!Prefs.vibrate) return
        // Notches closer than this blur into a buzz.
        val now = SystemClock.uptimeMillis()
        if (now - last < gap) return
        last = now
        v.vibrate(
            when {
                tick -> VibrationEffect.startComposition().addPrimitive(Composition.PRIMITIVE_TICK, force).compose()
                levels -> VibrationEffect.createOneShot(if (force > .5f) 6 else 4, (60 + force * 180).toInt())
                else -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            },
            touch,
        )
    }
}
