// Changed for Rethink Multi in 2026, see NOTICE.
package com.celzero.bravedns.ui.compose.controls

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator

/** Android timing semantics retained, but targets are snapshot values, never legacy Views. */
class ControlAnimator(private val state: ControlState) {
    private val targets = linkedMapOf<String, Float>()
    private var duration = 300L
    private var delay = 0L
    private var interpolator: TimeInterpolator? = null
    private var end: (() -> Unit)? = null
    private var active: AnimatorSet? = null
    fun alpha(value: Float) = apply { targets["alpha"] = value }
    fun scaleX(value: Float) = apply { targets["scaleX"] = value }
    fun scaleY(value: Float) = apply { targets["scaleY"] = value }
    fun translationX(value: Float) = apply { targets["translationX"] = value }
    fun translationY(value: Float) = apply { targets["translationY"] = value }
    fun rotation(value: Float) = apply { targets["rotation"] = value }
    fun setDuration(value: Long) = apply { duration = value }
    fun setStartDelay(value: Long) = apply { delay = value }
    fun setInterpolator(value: TimeInterpolator) = apply { interpolator = value }
    fun withEndAction(value: () -> Unit) = apply { end = value }
    fun cancel() { active?.removeAllListeners(); active?.cancel(); active = null; end = null; targets.clear() }
    fun start() {
        active?.removeAllListeners(); active?.cancel()
        val completion = end
        val values = targets.toMap()
        targets.clear(); end = null
        active = AnimatorSet().apply {
            playTogether(values.map { (name, value) -> ObjectAnimator.ofFloat(state, name, value) })
            duration = this@ControlAnimator.duration
            startDelay = delay
            this@ControlAnimator.interpolator?.let { interpolator = it }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { active = null; completion?.invoke() }
            })
            start()
        }
    }
}
