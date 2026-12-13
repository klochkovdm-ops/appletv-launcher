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
            intArrayOf(color("#34434F"),color("#1C2834")) else
            intArrayOf(color("#242B33"),color("#141A21"))).apply{
            cornerRadius=dp(c,radius).toFloat()
            setStroke(dp(c,if(focused)2 else 1),color(if(focused)"#D5E9FA" else "#303842"))
        }
    /** Quiet, dark card surface. Only the selected card has a visible edge. */
    fun appCard(c:Context,focused:Boolean):GradientDrawable=
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,if(focused)
            intArrayOf(color("#303C49"),color("#202A34")) else
            intArrayOf(color("#212730"),color("#151A21"))).apply{
            cornerRadius=dp(c,18).toFloat()
            if(!focused)setStroke(dp(c,1),color("#292F37"))
        }
    fun controlIcon(context:Context):Drawable=object:Drawable(){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c:Canvas){
            val save=c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat());c.scale(bounds.width()/24f,bounds.height()/24f)
            p.color=Color.WHITE;p.strokeWidth=1.7f;p.strokeCap=Paint.Cap.ROUND
            for((y,x) in listOf(5f to 9f,12f to 16f,19f to 8f)){
                c.drawLine(3f,y,21f,y,p);c.drawCircle(x,y,2.5f,p)
            }
            c.restoreToCount(save)
        }
        override fun getIntrinsicWidth()=dp(context,24)
        override fun getIntrinsicHeight()=dp(context,24)
        override fun setAlpha(alpha:Int){p.alpha=alpha}
        override fun setColorFilter(cf:ColorFilter?){p.colorFilter=cf}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
    fun wallpaper():Drawable=object:Drawable(){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG)
        private val arc=Path()
        private var base:Shader?=null
        private var light:Shader?=null
        private var bottom:Shader?=null
        private var horizon:Shader?=null
        override fun onBoundsChange(b:Rect){
            super.onBoundsChange(b)
            val w=b.width().toFloat();val h=b.height().toFloat()
            if(w<=0||h<=0)return
            base=LinearGradient(0f,0f,w,h,intArrayOf(color("#0D1118"),color("#090C11"),color("#10151C")),null,Shader.TileMode.CLAMP)
            light=RadialGradient(w*.09f,-h*.35f,w*.76f,intArrayOf(color("#263646"),0x55212E3D,Color.TRANSPARENT),floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
            bottom=RadialGradient(w*.94f,h*1.13f,w*.65f,intArrayOf(color("#B52A3D50"),0x33243343,Color.TRANSPARENT),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
            horizon=LinearGradient(w*.24f,h,w,h*.65f,intArrayOf(Color.TRANSPARENT,0x354D6984,0x18536E83),null,Shader.TileMode.CLAMP)
            arc.reset();arc.moveTo(w*.18f,h*1.12f);arc.cubicTo(w*.45f,h*.79f,w*.76f,h*.99f,w*1.08f,h*.56f)
        }
        override fun draw(c:Canvas){
            val w=bounds.width().toFloat();val h=bounds.height().toFloat()
            if(w<=0||h<=0)return
            val save=c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat())
            p.style=Paint.Style.FILL
            for(shader in listOf(base,light,bottom)){p.shader=shader;c.drawRect(0f,0f,w,h,p)}
            p.style=Paint.Style.STROKE;p.strokeWidth=1.5f;p.shader=horizon;c.drawPath(arc,p)
            p.shader=null;p.style=Paint.Style.FILL;c.restoreToCount(save)
        }
        override fun setAlpha(alpha:Int){}
        override fun setColorFilter(cf:ColorFilter?){}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.OPAQUE
    }
}
