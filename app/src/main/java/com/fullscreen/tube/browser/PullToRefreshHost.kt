package com.fullscreen.tube.browser

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ProgressBar
import kotlin.math.abs

internal fun computeDampedPullOffset(rawDy: Float, maxPullPx: Float): Float {
    if (rawDy <= 0f || maxPullPx <= 0f) return 0f
    return (rawDy * 0.45f).coerceAtMost(maxPullPx)
}

internal fun shouldTriggerPullRefresh(dampedOffset: Float, triggerThresholdPx: Float): Boolean =
    dampedOffset >= triggerThresholdPx && triggerThresholdPx > 0f

internal fun shouldInterceptPullToRefresh(
    isRefreshing: Boolean,
    isRefreshEnabled: Boolean,
    scrollY: Int,
    canScrollUp: Boolean,
    startY: Float,
    hostHeight: Int,
    dy: Float,
    dx: Float,
    touchSlop: Int
): Boolean {
    if (isRefreshing || !isRefreshEnabled) return false
    if (scrollY > 0 || canScrollUp) return false
    // Only allow pull-to-refresh from the upper 45% of the viewport so inner scrollable
    // sheets (such as YouTube Comments and Description panels) never get hijacked.
    if (hostHeight > 0 && startY > hostHeight * 0.45f) return false
    val deliberateSlop = touchSlop * 2.5f
    return dy > deliberateSlop && abs(dy) > abs(dx) * 1.35f
}

/**
 * Native FrameLayout host for WebView that implements Brave-style downward pull-to-refresh
 * without conflicting with WebView scrolling or pinch-to-zoom.
 */
internal class PullToRefreshHost(context: Context) : FrameLayout(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    private val triggerThresholdPx = 104f * density
    private val maxPullPx = 156f * density
    private val restingOffsetPx = 56f * density

    var isRefreshEnabled: () -> Boolean = { true }
    var activeWebViewProvider: () -> WebView? = { null }
    var onRefreshTriggered: () -> Unit = {}

    private var isDragging = false
    private var isRefreshing = false
    private var startX = 0f
    private var startY = 0f
    private var currentPullPx = 0f

    private val spinnerBadge: FrameLayout
    private val progressSpinner: ProgressBar

    init {
        val badgeSize = (40f * density).toInt()
        spinnerBadge = FrameLayout(context).apply {
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF1F2229"))
                setStroke((1.2f * density).toInt(), Color.parseColor("#FF353945"))
            }
            background = bg
            elevation = 8f * density
            visibility = View.GONE
            alpha = 0f
            translationY = -badgeSize.toFloat()
        }
        progressSpinner = ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#FFFF5500"))
            val pad = (8f * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        spinnerBadge.addView(
            progressSpinner,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        addView(
            spinnerBadge,
            LayoutParams(badgeSize, badgeSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        )
    }

    override fun onViewAdded(child: View?) {
        super.onViewAdded(child)
        if (child !== spinnerBadge && spinnerBadge.parent === this) {
            spinnerBadge.bringToFront()
        }
    }

    fun setRefreshing(refreshing: Boolean) {
        if (isRefreshing == refreshing) return
        isRefreshing = refreshing
        if (refreshing) {
            spinnerBadge.visibility = View.VISIBLE
            spinnerBadge.bringToFront()
            spinnerBadge.animate()
                .translationY(restingOffsetPx)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .start()
        } else if (!isDragging) {
            hideSpinner()
        }
    }

    private fun hideSpinner() {
        currentPullPx = 0f
        spinnerBadge.animate()
            .translationY(-spinnerBadge.height.toFloat().coerceAtLeast(40f * density))
            .alpha(0f)
            .setDuration(180L)
            .withEndAction {
                if (!isRefreshing && !isDragging) {
                    spinnerBadge.visibility = View.GONE
                }
            }
            .start()
    }

    private fun canStartPull(): Boolean {
        if (isRefreshing || !isRefreshEnabled()) return false
        val wv = activeWebViewProvider() ?: return false
        return wv.scrollY <= 0 && !wv.canScrollVertically(-1)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount > 1) {
            isDragging = false
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val wv = activeWebViewProvider()
                val dx = ev.x - startX
                val dy = ev.y - startY
                if (wv == null || !shouldInterceptPullToRefresh(
                        isRefreshing = isRefreshing,
                        isRefreshEnabled = isRefreshEnabled(),
                        scrollY = wv.scrollY,
                        canScrollUp = wv.canScrollVertically(-1),
                        startY = startY,
                        hostHeight = height,
                        dy = dy,
                        dx = dx,
                        touchSlop = touchSlop
                    )
                ) {
                    isDragging = false
                    return false
                }
                isDragging = true
                spinnerBadge.visibility = View.VISIBLE
                spinnerBadge.bringToFront()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 1) {
            isDragging = false
            if (!isRefreshing) hideSpinner()
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!isDragging) return false
                val dy = event.y - startY
                currentPullPx = computeDampedPullOffset(dy, maxPullPx)
                val fraction = (currentPullPx / triggerThresholdPx).coerceIn(0f, 1f)
                spinnerBadge.visibility = View.VISIBLE
                spinnerBadge.translationY = currentPullPx - (20f * density)
                spinnerBadge.alpha = fraction.coerceAtLeast(0.2f)
                val scale = 0.72f + 0.28f * fraction
                spinnerBadge.scaleX = scale
                spinnerBadge.scaleY = scale
                spinnerBadge.rotation = fraction * 270f
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!isDragging) return false
                isDragging = false
                if (shouldTriggerPullRefresh(currentPullPx, triggerThresholdPx)) {
                    setRefreshing(true)
                    onRefreshTriggered()
                } else {
                    hideSpinner()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                if (!isRefreshing) hideSpinner()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
