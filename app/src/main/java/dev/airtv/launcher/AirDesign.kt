package dev.airtv.launcher

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/** Shared static visual language. No blur, bitmap wallpaper or continuous animation. */
internal object AirDesign{
    fun color(s:String)=Color.parseColor(s)
    fun dp(c:Context,n:Int)=(c.resources.displayMetrics.density*n).toInt()
    fun card(c:Context,focused:Boolean=false,radius:Int=16):GradientDrawable=
        GradientDrawable(GradientDrawable.Orientation.TL_BR,if(focused)
            intArrayOf(color("#28588B"),color("#122C50")) else
            intArrayOf(color("#243750"),color("#101B30"))).apply{
            cornerRadius=dp(c,radius).toFloat()
            setStroke(dp(c,if(focused)2 else 1),color(if(focused)"#86DFFF" else "#41536F"))
        }
    fun wallpaper():Drawable=object:Drawable(){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG)
        private val upper=Path()
        private val lower=Path()
        private var base:Shader?=null
        private var blue:Shader?=null
        private var edge:Shader?=null
        override fun onBoundsChange(b:Rect){
            super.onBoundsChange(b)
            val w=b.width().toFloat();val h=b.height().toFloat()
            if(w<=0||h<=0)return
            base=LinearGradient(0f,0f,w,h,intArrayOf(color("#071324"),color("#0A1B35"),color("#040B16")),null,Shader.TileMode.CLAMP)
            blue=LinearGradient(0f,0f,w,h,intArrayOf(color("#132B52"),color("#174477"),color("#09172E")),null,Shader.TileMode.CLAMP)
            edge=LinearGradient(0f,0f,w,h,intArrayOf(color("#103D75"),color("#54BDFF"),color("#163C76")),null,Shader.TileMode.CLAMP)
            upper.reset();upper.moveTo(0f,0f);upper.lineTo(w*.70f,0f)
            upper.cubicTo(w*.40f,h*.05f,w*.13f,h*.24f,0f,h*.56f);upper.close()
            lower.reset();lower.moveTo(w,h*.48f);lower.cubicTo(w*.82f,h*.79f,w*.48f,h*.75f,w*.30f,h)
            lower.lineTo(w,h);lower.close()
        }
        override fun draw(c:Canvas){
            val w=bounds.width().toFloat();val h=bounds.height().toFloat()
            if(w<=0||h<=0)return
            val saved=c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat())
            p.style=Paint.Style.FILL;p.shader=base;c.drawRect(0f,0f,w,h,p)
            p.shader=blue;c.drawPath(upper,p);c.drawPath(lower,p)
            p.style=Paint.Style.STROKE;p.strokeWidth=1.3f;p.shader=edge
            c.drawPath(upper,p);c.drawPath(lower,p)
            p.shader=null;p.style=Paint.Style.FILL
            c.restoreToCount(saved)
        }
        override fun setAlpha(alpha:Int){}
        override fun setColorFilter(cf:ColorFilter?){}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.OPAQUE
    }
}
