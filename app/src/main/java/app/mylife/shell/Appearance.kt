package app.mylife.shell

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

internal object Palette {
    val canvas = Color.rgb(244,243,246)
    val ink = Color.rgb(44,34,41)
    val rose = Color.rgb(145,28,77)
    val blush = Color.rgb(249,231,239)
    val line = Color.rgb(218,208,215)
}
internal fun Context.px(n: Int) = (resources.displayMetrics.density*n+0.5f).toInt()
internal fun Context.surface(color: Int, radius: Int, border: Boolean=false) = GradientDrawable().apply {
    setColor(color)
    cornerRadius=px(radius).toFloat()
    if(border) setStroke(px(1),Palette.line)
}
internal fun Button.roundAction(primary: Boolean=false) {
    backgroundTintList=null
    stateListAnimator=null
    isAllCaps=false
    minHeight=context.px(48)
    minimumHeight=context.px(48)
    minWidth=0
    setPadding(context.px(12),context.px(8),context.px(12),context.px(8))
    setTextColor(if(primary) Color.WHITE else Palette.rose)
    textSize=15f
    typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    background=RippleDrawable(ColorStateList.valueOf(0x337F4160),
        context.surface(if(primary) Palette.rose else Palette.blush,16),null)
}
internal fun EditText.roundField() {
    backgroundTintList=null
    background=context.surface(Color.WHITE,16,true)
    setPadding(context.px(16),context.px(10),context.px(16),context.px(10))
    minHeight=context.px(50)
    textSize=16f
    setTextColor(Palette.ink)
    setHintTextColor(Color.rgb(103,91,100))
}
internal fun Context.block(gap:Int=10) = LinearLayout.LayoutParams(-1,-2).apply {topMargin=px(gap)}
internal fun Context.heading(value:String,size:Int)=TextView(this).apply {
    text=value
    textSize=size.toFloat()
    setTextColor(Palette.ink)
    typeface=Typeface.DEFAULT_BOLD
}
internal fun AlertDialog.Builder.showStyled() {
    val dialog=create()
    dialog.show()
    val ctx=dialog.context
    dialog.window?.apply {
        setBackgroundDrawable(InsetDrawable(ctx.surface(Color.WHITE,24),ctx.px(12)))
        decorView.clipToOutline=true
        setDimAmount(0.42f)
    }
    dialog.findViewById<TextView>(android.R.id.message)?.apply { setTextColor(Palette.ink); textSize=16f }
    for(which in listOf(AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_POSITIVE)) {
        dialog.getButton(which)?.takeIf { it.visibility==View.VISIBLE }?.apply {
            roundAction(which==AlertDialog.BUTTON_POSITIVE)
            (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { it.marginStart=ctx.px(4);layoutParams=it }
        }
    }
}
internal fun Activity.notice(message:String?) {
    val root=findViewById<FrameLayout>(android.R.id.content)
    root.findViewWithTag<View>("mylife.notice")?.let(root::removeView)
    val label=TextView(this).apply {
        tag="mylife.notice"
        text=message ?: "Не удалось выполнить операцию"
        textSize=16f
        setTextColor(Color.WHITE)
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        background=surface(Palette.ink,16)
        setPadding(px(16),px(12),px(16),px(12))
        setOnClickListener {root.removeView(this)}
    }
    val params=FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply {
        setMargins(px(16),(root.rootWindowInsets?.systemWindowInsetTop ?: 0)+px(12),px(16),0)
    }
    root.addView(label,params)
    label.postDelayed({root.removeView(label)},5500)
}