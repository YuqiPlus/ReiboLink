package dev.linkcatch.app

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.widget.*

open class Ui : Activity() {
    internal val Int.dp: Int get() = (this * resources.displayMetrics.density + .5f).toInt()
    internal val full = MATCH_PARENT
    internal val wrap = WRAP_CONTENT
    internal val screen get() = resources.configuration.screenWidthDp

    internal fun View.pad(h: Int, v: Int = h) = setPadding(h.dp, v.dp, h.dp, v.dp)

    internal fun box(radius: Int, tint: Int = white, border: Int? = null) = GradientDrawable().apply {
        cornerRadius = radius.dp.toFloat()
        setColor(tint)
        if (border != null) setStroke(1.dp, border)
    }

    internal fun View.action(radius: Int = 12, tint: Int = Color.TRANSPARENT, onTap: () -> Unit) {
        background = RippleDrawable(ColorStateList.valueOf(if (tint == blue) 0x33FFFFFF else 0x164758EE),
            box(radius, tint), box(radius))
        isFocusable = true
        setOnClickListener { onTap() }
    }

    internal fun label(value: String, size: Int = 15, tint: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(tint)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

    internal fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun <T : View> LinearLayout.put(
        child: T, w: Int = full, h: Int = wrap, weight: Float = 0f, top: Int = 0, left: Int = 0
    ): T {
        val lp = LinearLayout.LayoutParams(if (w > 0) w.dp else w, if (h > 0) h.dp else h, weight)
        lp.setMargins(left.dp, top.dp, 0, 0)
        addView(child, lp)
        return child
    }

    internal fun LinearLayout.spring() = put(Space(this@Ui),0,0,1f)
    internal fun LinearLayout.divider() = put(View(this@Ui).apply { setBackgroundColor(color("F0F1F7")) }, full, 1)
    internal fun iconButton(icon: Icon, desc: String, onTap: () -> Unit) = row().apply {
        gravity = Gravity.CENTER
        contentDescription = desc
        put(Art(this@Ui,icon),22,22)
        action(22,white,onTap)
    }

    internal fun sheet(title: String, body: LinearLayout.(Dialog) -> Unit) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val container = column().apply {
            background = box(25)
            setPadding(20.dp,18.dp,20.dp,18.dp)
            put(row().apply {
                put(label(title,20,bold=true),0,wrap,1f)
                put(iconButton(Icon.CROSS,"关闭") { dialog.dismiss() },42,42)
            })
            val content = column()
            content.body(dialog)
            val scroll = ScrollView(this@Ui).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            }
            put(scroll,top=10)
        }
        dialog.setContentView(container)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setDimAmount(.32f)
        }
        dialog.show()
        dialog.window?.setLayout(minOf((screen - 32).dp,490.dp),wrap)
    }

    internal fun message(value: String) = Toast.makeText(this,value,Toast.LENGTH_SHORT).show()

    internal fun fitInsets(root: View) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        } else root.fitsSystemWindows = true
    }
}
