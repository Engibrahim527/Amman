package app.amaan.family.child

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.amaan.family.R
import app.amaan.family.core.LockReason
import app.amaan.family.core.Prefs

/**
 * Full-screen lock drawn above every other app. Only the parent PIN (on this phone)
 * or a command from the parent's phone removes it. Phone calls stay possible.
 */
class LockOverlay(private val ctx: Context, private val onUnlocked: () -> Unit) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private lateinit var reasonView: TextView
    private lateinit var pinBox: LinearLayout
    private lateinit var pinField: EditText
    private lateinit var errorView: TextView
    var hiddenForCall = false
        private set
    var hiddenAt = 0L
        private set

    val isShowing get() = root != null

    fun show(reason: LockReason) {
        if (!Settings.canDrawOverlays(ctx)) return
        hiddenForCall = false
        if (root == null) create()
        reasonView.text = ctx.getString(
            when (reason) {
                LockReason.BEDTIME -> R.string.lock_reason_bedtime
                LockReason.LIMIT -> R.string.lock_reason_limit
                else -> R.string.lock_reason_manual
            }
        )
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    /** Temporarily step aside so the child can make a phone call. */
    fun hideForCall() {
        if (!hiddenForCall) hiddenAt = System.currentTimeMillis()
        hide()
        hiddenForCall = true
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun create() {
        val frame = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP && pinBox.visibility == View.VISIBLE) closePin()
                    return true // back does nothing while locked
                }
                return super.dispatchKeyEvent(event)
            }
        }
        frame.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0B3B3A"), Color.parseColor("#0F766E"))
        )
        @Suppress("DEPRECATION")
        frame.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        col.addView(TextView(ctx).apply {
            text = "🌙"; textSize = 64f; gravity = Gravity.CENTER
        })
        col.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.lock_title)
            textSize = 28f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(8))
        })
        reasonView = TextView(ctx).apply {
            textSize = 18f; setTextColor(Color.parseColor("#CCFFFFFF")); gravity = Gravity.CENTER
        }
        col.addView(reasonView)

        pinField = EditText(ctx).apply {
            hint = ctx.getString(R.string.lock_pin_hint)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#88FFFFFF"))
            gravity = Gravity.CENTER; textSize = 22f
        }
        errorView = TextView(ctx).apply {
            setTextColor(Color.parseColor("#FFB4AB")); gravity = Gravity.CENTER
        }
        pinBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(24), 0, 0)
            addView(pinField)
            addView(errorView)
            addView(pill(ctx.getString(R.string.lock_open), filled = true) { tryPin() })
        }
        col.addView(pinBox)

        val bottom = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), 0, dp(24), dp(40))
            addView(pill("📞  " + ctx.getString(R.string.lock_call), filled = false) { openDialer() })
            addView(pill(ctx.getString(R.string.lock_parent_unlock), filled = false) { openPin() })
        }

        frame.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        frame.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.OPAQUE
        ).apply {
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (android.os.Build.VERSION.SDK_INT >= 28)
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        runCatching { wm.addView(frame, lp); root = frame }
    }

    private fun pill(label: String, filled: Boolean, onClick: () -> Unit) = Button(ctx).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(if (filled) Color.parseColor("#0B3B3A") else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(28).toFloat()
            if (filled) setColor(Color.WHITE) else {
                setColor(Color.parseColor("#22FFFFFF"))
            }
        }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(12) }
        setOnClickListener { onClick() }
    }

    private fun openPin() {
        pinBox.visibility = View.VISIBLE
        errorView.text = ""
        pinField.requestFocus()
        ctx.getSystemService(InputMethodManager::class.java)
            .showSoftInput(pinField, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closePin() {
        pinField.setText("")
        pinBox.visibility = View.GONE
        ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(pinField.windowToken, 0)
    }

    private fun tryPin() {
        when (Prefs.checkPin(pinField.text.toString())) {
            null -> { closePin(); ChildCore.pinUnlock(); hide(); onUnlocked() }
            "locked" -> errorView.text = ctx.getString(R.string.pin_locked_out)
            else -> errorView.text = ctx.getString(R.string.pin_wrong)
        }
        pinField.setText("")
    }

    private fun openDialer() {
        hideForCall()
        ctx.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
