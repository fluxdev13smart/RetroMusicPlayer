package code.name.monkey.retromusic.service

import android.animation.Animator
import android.animation.ValueAnimator
import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.animation.DecelerateInterpolator
import android.provider.Settings
import androidx.core.animation.doOnEnd
import code.name.monkey.retromusic.service.playback.Playback
import code.name.monkey.retromusic.util.PreferenceUtil

class AudioFader {
    companion object {
        fun createFadeAnimator(
            context: Context,
            fadeInMp: MediaPlayer,
            fadeOutMp: MediaPlayer,
            endAction: (animator: Animator) -> Unit, /* Code to run when Animator Ends*/
        ): Animator? {
            // Get Global animator scale
            val animScale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

            // Set duration according to the global animation scale, so cross-fade actually lasts for the duration set by the user
            val duration = (PreferenceUtil.crossFadeDuration * 1000 ) / animScale
            if (duration == 0F) {
                return null
            }
            return ValueAnimator.ofFloat(0f, 1f).apply {
                this.duration = duration.toLong()
                addUpdateListener { animation: ValueAnimator ->
                    fadeInMp.setVolume(
                        animation.animatedValue as Float, animation.animatedValue as Float
                    )
                    fadeOutMp.setVolume(1 - animation.animatedValue as Float,
                        1 - animation.animatedValue as Float)
                }
                doOnEnd {
                    endAction(it)
                }
            }
        }

        private const val SOFT_START_LEVEL = 0.3f
        private const val SOFT_START_MILLIS = 900L

        /**
         * A new song starts a little quieter and rises to the normal volume, so changing songs
         * does not feel so abrupt.
         */
        fun startSoftStart(playback: Playback) {
            val run = Runnable {
                playback.setVolume(SOFT_START_LEVEL)
                ValueAnimator.ofFloat(SOFT_START_LEVEL, 1f).apply {
                    duration = SOFT_START_MILLIS
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { playback.setVolume(it.animatedValue as Float) }
                    doOnEnd { playback.setVolume(1f) }
                    start()
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) run.run()
            else Handler(Looper.getMainLooper()).post(run)
        }

        fun startFadeAnimator(
            playback: Playback,
            fadeIn: Boolean, /* fadeIn -> true  fadeOut -> false*/
            callback: Runnable? = null, /* Code to run when Animator Ends*/
        ) {
            val duration = PreferenceUtil.audioFadeDuration.toLong()
            if (duration == 0L) {
                callback?.run()
                return
            }
            val startValue = if (fadeIn) 0f else 1.0f
            val endValue = if (fadeIn) 1.0f else 0f
            val animator = ValueAnimator.ofFloat(startValue, endValue)
            animator.duration = duration
            animator.addUpdateListener { animation: ValueAnimator ->
                playback.setVolume(animation.animatedValue as Float)
            }
            animator.doOnEnd {
                callback?.run()
            }
            animator.start()
        }
    }
}