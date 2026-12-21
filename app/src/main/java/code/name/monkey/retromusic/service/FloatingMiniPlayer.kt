package code.name.monkey.retromusic.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.cluster.ClusterMusicBridge
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.glide.RetroGlideExtension.getSongModel
import code.name.monkey.retromusic.glide.RetroGlideExtension.songCoverOptions
import code.name.monkey.retromusic.util.PreferenceUtil
import com.bumptech.glide.Glide
import java.lang.ref.WeakReference

/**
 * Small draggable player drawn over other apps while the app itself is in the background.
 * Needs the "Display over other apps" permission and the matching setting turned on.
 */
object FloatingMiniPlayer {

    private const val PREFS_NAME = "floating_mini_player"
    private const val KEY_X = "x"
    private const val KEY_Y = "y"
    private const val BACKGROUND_DELAY_MS = 500L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var serviceRef: WeakReference<MusicService>? = null

    private var rootView: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var titleView: TextView? = null
    private var artistView: TextView? = null
    private var artView: ImageView? = null
    private var playPauseView: ImageView? = null
    private var shownSongId = Long.MIN_VALUE

    // Collapsed = just the cover as a small round logo. Expanded = the card with the controls.
    private var expanded = false
    private var expandAnimator: ValueAnimator? = null
    private var snapAnimator: ValueAnimator? = null
    private var setExpansion: ((Float) -> Unit)? = null
    private var collapsedX = 0
    private var collapsedY = 0

    private const val IDLE_COLLAPSE_MS = 3000L
    private val collapseRunnable = Runnable { collapse() }

    private var appInForeground = true
    private var dismissedUntilNextForeground = false

    private val refreshRunnable = Runnable { refreshNow() }

    /** Set while the person is on the system permission screen, so we can switch on after it. */
    private var pendingEnable = false

    /** True when the setting is on and the system allows drawing over other apps. */
    fun isOn(context: Context): Boolean =
        PreferenceUtil.isFloatingMiniPlayer && Settings.canDrawOverlays(context)

    /** Text for the player menu item, e.g. "Floating player: On". */
    fun menuTitle(context: Context): String = context.getString(
        if (isOn(context)) R.string.floating_player_on else R.string.floating_player_off
    )

    /** Switches the floating player on or off. Returns the new state. */
    fun toggle(activity: Activity): Boolean {
        if (isOn(activity)) {
            PreferenceUtil.isFloatingMiniPlayer = false
            refresh()
            return false
        }
        if (Settings.canDrawOverlays(activity)) {
            PreferenceUtil.isFloatingMiniPlayer = true
            activity.showToast(R.string.floating_player_turned_on)
            return true
        }
        pendingEnable = true
        requestPermission(activity)
        return false
    }

    /**
     * Call when the player screen comes back. If the person just allowed "Display over other
     * apps", the floating player is switched on without another tap. Returns true if it was.
     */
    fun finishPendingEnable(context: Context): Boolean {
        if (!pendingEnable) return false
        pendingEnable = false
        if (!Settings.canDrawOverlays(context)) return false
        PreferenceUtil.isFloatingMiniPlayer = true
        context.showToast(R.string.floating_player_turned_on)
        return true
    }

    /**
     * Opens the system screen for "Display over other apps". Some car systems do not have it; then
     * the permission is given through the car's own ADB, if that is available.
     */
    fun requestPermission(context: Context) {
        val intents = listOf(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + context.packageName)
            ),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        )
        for (intent in intents) {
            try {
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                context.showToast(R.string.floating_player_need_permission)
                return
            } catch (e: Exception) {
                // Try the next form, then the ADB fallback.
            }
        }
        val appContext = context.applicationContext
        Thread {
            val granted = ClusterMusicBridge.grantOverlayPermission(
                appContext, ClusterMusicBridge.DEFAULT_PORT
            )
            mainHandler.post {
                if (granted) {
                    pendingEnable = false
                    PreferenceUtil.isFloatingMiniPlayer = true
                    appContext.showToast(R.string.floating_player_permission_granted)
                } else {
                    pendingEnable = false
                    appContext.showToast(R.string.floating_player_permission_failed)
                }
            }
        }.start()
    }

    fun attachService(service: MusicService?) {
        serviceRef = service?.let { WeakReference(it) }
        if (service == null) hide()
    }

    /** Called from the activity lifecycle tracker in [code.name.monkey.retromusic.App]. */
    fun setAppInForeground(foreground: Boolean) {
        appInForeground = foreground
        if (foreground) dismissedUntilNextForeground = false
        mainHandler.removeCallbacks(refreshRunnable)
        // Small delay so a screen rotation (stop then start) does not make the overlay flicker.
        mainHandler.postDelayed(refreshRunnable, if (foreground) 0L else BACKGROUND_DELAY_MS)
    }

    /** Called whenever the song or play state changes. */
    fun refresh() {
        mainHandler.post(refreshRunnable)
    }

    fun hide() {
        mainHandler.post { removeView() }
    }

    private fun refreshNow() {
        val service = serviceRef?.get() ?: return removeView()
        val context = service.applicationContext
        val song = service.currentSong
        val allowed = PreferenceUtil.isFloatingMiniPlayer &&
                !appInForeground &&
                !dismissedUntilNextForeground &&
                song.id != -1L &&
                Settings.canDrawOverlays(context)
        if (!allowed) {
            removeView()
            return
        }
        try {
            if (rootView == null) createView(service)
            updateContent(service, song.id)
        } catch (e: Exception) {
            // Overlay not permitted or window manager unavailable: give up quietly.
            removeView()
        }
    }

    private fun updateContent(service: MusicService, songId: Long) {
        val song = service.currentSong
        titleView?.text = song.title
        artistView?.text = song.artistName
        playPauseView?.setImageResource(
            if (service.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
        )
        if (songId != shownSongId) {
            shownSongId = songId
            artView?.let {
                Glide.with(service.applicationContext)
                    .asBitmap()
                    .songCoverOptions(song)
                    .load(getSongModel(song))
                    .into(it)
            }
        }
    }

    /** The overlay root; reports every touch so the 3-second "idle" timer can start over. */
    private class TouchAwareFrame(context: Context, private val onTouched: () -> Unit) :
        FrameLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            onTouched()
            return super.dispatchTouchEvent(ev)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createView(service: MusicService) {
        val context = service.applicationContext
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        fun px(value: Int) = (value * density).toInt()
        fun pxf(value: Float) = value * density

        val shadowRoom = px(8)
        val collapsedSize = px(56)
        val expandedWidth = px(340)
        val expandedHeight = px(64)
        val windowCollapsed = collapsedSize + shadowRoom * 2
        val windowExpanded = expandedWidth + shadowRoom * 2
        val edgeMargin = px(4)
        val easing = PathInterpolator(0.2f, 0f, 0f, 1f)

        val cardBackground = GradientDrawable().apply {
            cornerRadius = pxf(28f)
            setColor(Color.parseColor("#F2212121"))
            setStroke(px(1), Color.parseColor("#33FFFFFF"))
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBackground
            clipToOutline = true
            elevation = pxf(8f)
            setPadding(px(4), px(4), px(4), px(4))
        }

        var artRadius = pxf(24f)
        val art = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(px(48), px(48))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, artRadius)
                }
            }
            clipToOutline = true
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(px(120), LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = px(8); marginEnd = px(4) }
        }
        val title = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val artist = TextView(context).apply {
            setTextColor(Color.parseColor("#B3FFFFFF"))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(title)
        texts.addView(artist)

        fun button(icon: Int, description: String, action: () -> Unit) =
            ImageView(context).apply {
                setImageResource(icon)
                setColorFilter(Color.WHITE)
                contentDescription = description
                setPadding(px(4), px(4), px(4), px(4))
                layoutParams = LinearLayout.LayoutParams(px(36), px(36))
                setOnClickListener { action() }
            }

        val previous = button(R.drawable.ic_skip_previous, "Previous") {
            service.playPreviousSong(true)
        }
        val playPause = button(R.drawable.ic_play_arrow, "Play or pause") {
            if (service.isPlaying) service.pause() else service.play()
        }
        val next = button(R.drawable.ic_skip_next, "Next") {
            service.playNextSong(true)
        }
        // The X closes the player completely; it does not shrink back to the logo.
        val close = button(R.drawable.ic_close, "Close") {
            dismissedUntilNextForeground = true
            removeView()
        }

        val controls = listOf<View>(texts, previous, playPause, next, close)
        card.addView(art)
        controls.forEach { card.addView(it) }

        val root = TouchAwareFrame(context) {
            if (expanded) scheduleCollapse()
        }.apply {
            setPadding(shadowRoom, shadowRoom, shadowRoom, shadowRoom)
            clipChildren = false
            clipToPadding = false
        }
        root.addView(card, FrameLayout.LayoutParams(collapsedSize, collapsedSize))

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val maxY = (metrics.heightPixels - windowCollapsed).coerceAtLeast(0)
        collapsedX = prefs.getInt(KEY_X, edgeMargin)
            .coerceIn(0, (metrics.widthPixels - windowCollapsed).coerceAtLeast(0))
        collapsedY = prefs.getInt(KEY_Y, px(120)).coerceIn(0, maxY)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = collapsedX
            y = collapsedY
        }

        fun updateWindow() {
            try {
                windowManager.updateViewLayout(root, layoutParams)
            } catch (_: Exception) {
            }
        }

        /** 0 = the round logo, 1 = the full card. Everything moves together from this one value. */
        val expandedX = {
            collapsedX.coerceAtMost(metrics.widthPixels - windowExpanded - edgeMargin).coerceAtLeast(0)
        }
        var progress = 0f
        fun applyExpansion(t: Float) {
            progress = t
            val size = card.layoutParams as FrameLayout.LayoutParams
            size.width = (collapsedSize + (expandedWidth - collapsedSize) * t).toInt()
            size.height = (collapsedSize + (expandedHeight - collapsedSize) * t).toInt()
            card.layoutParams = size
            val padding = (px(4) + px(4) * t).toInt()
            card.setPadding(padding, padding, padding, padding)
            cardBackground.cornerRadius = pxf(28f) - pxf(12f) * t
            artRadius = pxf(24f) - pxf(14f) * t
            art.invalidateOutline()
            card.invalidateOutline()
            val controlsAlpha = ((t - 0.3f) / 0.7f).coerceIn(0f, 1f)
            controls.forEach {
                it.alpha = controlsAlpha
                it.visibility = if (t <= 0f) View.INVISIBLE else View.VISIBLE
            }
            layoutParams.x = (collapsedX + (expandedX() - collapsedX) * t).toInt()
            layoutParams.y = (collapsedY - px(4) * t).toInt()
            updateWindow()
        }

        fun animateTo(target: Float) {
            expandAnimator?.cancel()
            val animator = ValueAnimator.ofFloat(progress, target).apply {
                duration = if (target > progress) 300L else 260L
                interpolator = easing
                addUpdateListener { applyExpansion(it.animatedValue as Float) }
            }
            expandAnimator = animator
            animator.start()
        }
        setExpansion = { target -> animateTo(target) }
        applyExpansion(0f)

        // Drag by touching the card; a tap without movement expands the logo, or opens the app
        // when the card is already open.
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        card.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                // Taps and drags wait for the open/close animation to finish.
                if (expandAnimator?.isRunning == true) return true
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        snapAnimator?.cancel()
                        startX = layoutParams.x
                        startY = layoutParams.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - touchX
                        val dy = event.rawY - touchY
                        if (!moved && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            moved = true
                        }
                        if (moved) {
                            layoutParams.x = startX + dx.toInt()
                            layoutParams.y = (startY + dy.toInt()).coerceIn(0, maxY)
                            updateWindow()
                        }
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        if (event.action == MotionEvent.ACTION_CANCEL) return true
                        if (moved) {
                            // The logo rests against the nearer side of the screen.
                            val width = if (expanded) windowExpanded else windowCollapsed
                            val centre = layoutParams.x + width / 2
                            val toLeft = centre < metrics.widthPixels / 2
                            collapsedX = if (toLeft) edgeMargin
                            else metrics.widthPixels - windowCollapsed - edgeMargin
                            collapsedY = layoutParams.y + if (expanded) px(4) else 0
                            prefs.edit().putInt(KEY_X, collapsedX).putInt(KEY_Y, collapsedY).apply()
                            // Glide to the resting place; the open card first fits on screen.
                            val targetX = if (expanded) expandedX() else collapsedX
                            val targetY = if (expanded) collapsedY - px(4) else layoutParams.y
                            val fromX = layoutParams.x
                            val fromY = layoutParams.y
                            snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                                duration = 240
                                interpolator = easing
                                addUpdateListener {
                                    val f = it.animatedValue as Float
                                    layoutParams.x = (fromX + (targetX - fromX) * f).toInt()
                                    layoutParams.y = (fromY + (targetY - fromY) * f).toInt()
                                    updateWindow()
                                }
                                start()
                            }
                            if (expanded) scheduleCollapse()
                        } else if (expanded) {
                            openApp(context)
                        } else {
                            expand()
                        }
                    }
                }
                return true
            }
        })

        windowManager.addView(root, layoutParams)

        // Appears with a short fade and grow instead of popping in.
        card.alpha = 0f
        card.scaleX = 0.8f
        card.scaleY = 0.8f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(easing).start()

        expanded = false
        rootView = root
        params = layoutParams
        titleView = title
        artistView = artist
        artView = art
        playPauseView = playPause
        shownSongId = Long.MIN_VALUE
    }

    private fun expand() {
        if (expanded) return
        expanded = true
        setExpansion?.invoke(1f)
        scheduleCollapse()
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        mainHandler.removeCallbacks(collapseRunnable)
        setExpansion?.invoke(0f)
    }

    /** Starts the 3-second countdown again; the card shrinks back to the logo when it ends. */
    private fun scheduleCollapse() {
        mainHandler.removeCallbacks(collapseRunnable)
        mainHandler.postDelayed(collapseRunnable, IDLE_COLLAPSE_MS)
    }

    private fun openApp(context: Context) {
        val intent = Intent(context, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        context.startActivity(intent)
    }

    private fun removeView() {
        val view = rootView ?: return
        try {
            val windowManager =
                view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager.removeViewImmediate(view)
        } catch (_: Exception) {
        }
        mainHandler.removeCallbacks(collapseRunnable)
        expandAnimator?.cancel()
        snapAnimator?.cancel()
        expandAnimator = null
        snapAnimator = null
        setExpansion = null
        expanded = false
        rootView = null
        params = null
        titleView = null
        artistView = null
        artView = null
        playPauseView = null
        shownSongId = Long.MIN_VALUE
    }
}
