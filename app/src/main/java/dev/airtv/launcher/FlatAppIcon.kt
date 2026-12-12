package dev.airtv.launcher

import android.content.Context
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import java.util.Locale

/** Flat vector launcher marks, drawn on a consistent rounded-square optical grid.
 *  Other applications retain their own installed icons. No remote image requests.
 */
internal class FlatAppIcon(context:Context,private val pkg:String,title:String){
    private val name=title.lowercase(Locale.ROOT)
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path=Path()
    private val rect=RectF()
    private val face=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val native:Drawable?=try{context.packageManager.getApplicationIcon(pkg).mutate()}catch(_:Exception){null}
    private fun c(s:String)=Color.parseColor(s)
    private fun fill(color:Int){p.color=color;p.style=Paint.Style.FILL;p.shader=null}
    private fun round(cv:Canvas,x:Float,y:Float,w:Float,h:Float,r:Float,col:Int){
        fill(col);rect.set(x,y,x+w,y+h);cv.drawRoundRect(rect,r,r,p)
    }
    private fun badge(cv:Canvas,col:Int){round(cv,0f,0f,100f,100f,24f,col)}
    private fun poly(cv:Canvas,col:Int,vararg xy:Float){
        if(xy.size<6)return
        path.reset();path.moveTo(xy[0],xy[1])
        for(i in 2 until xy.size step 2)path.lineTo(xy[i],xy[i+1])
        path.close();fill(col);cv.drawPath(path,p)
    }
    private fun circle(cv:Canvas,x:Float,y:Float,r:Float,col:Int){fill(col);cv.drawCircle(x,y,r,p)}
    private fun stroke(col:Int,width:Float){p.shader=null;p.color=col;p.style=Paint.Style.STROKE;p.strokeWidth=width;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND}
    private fun line(cv:Canvas,col:Int,width:Float,vararg xy:Float){
        path.reset();path.moveTo(xy[0],xy[1]);for(i in 2 until xy.size step 2)path.lineTo(xy[i],xy[i+1]);stroke(col,width);cv.drawPath(path,p);p.style=Paint.Style.FILL
    }
    private fun mark(cv:Canvas,s:String,size:Float,col:Int=Color.WHITE){
        fill(col);p.typeface=face;p.textSize=size;p.textAlign=Paint.Align.CENTER
        cv.drawText(s,50f,50f-(p.ascent()+p.descent())/2,p)
        p.textAlign=Paint.Align.LEFT
    }
    fun draw(canvas:Canvas,x:Float,y:Float,size:Float){
        val save=canvas.save();canvas.translate(x,y);canvas.scale(size/100f,size/100f)
        try{
            when{
                pkg=="airtv.internal.vacuum"->{
                    badge(canvas,c("#D68B25"))
                    val white=Color.WHITE
                    line(canvas,white,7f,21f,47f,50f,23f,79f,47f)
                    line(canvas,white,7f,29f,43f,29f,76f,71f,76f,71f,43f)
                    round(canvas,44f,55f,13f,21f,3f,white)
                }
                pkg=="com.google.android.youtube.tv"||pkg=="com.google.android.youtube"||name.contains("youtube")->{
                    badge(canvas,c("#F20C34"))
                    poly(canvas,Color.WHITE,37f,25f,37f,75f,76f,50f)
                }
                pkg=="com.spotify.tv.android"||pkg=="com.spotify.music"||name=="spotify"->{
                    badge(canvas,c("#1ED760"))
                    for(i in 0..2){
                        val y0=36f+i*12;val left=25f+i*3;val right=76f-i*5
                        path.reset();path.moveTo(left,y0);path.cubicTo(43f,y0-6f,61f,y0-4f,right,y0+6f)
                        stroke(c("#191414"),7f-i*1.4f);canvas.drawPath(path,p)
                    }
                    p.style=Paint.Style.FILL
                }
                pkg=="com.android.vending"->{
                    badge(canvas,c("#20262E"))
                    poly(canvas,c("#00D2FF"),23f,18f,23f,82f,55f,50f)
                    poly(canvas,c("#00E676"),23f,18f,71f,43f,55f,50f)
                    poly(canvas,c("#FFCE00"),55f,50f,71f,43f,85f,50f,71f,57f)
                    poly(canvas,c("#FF3D55"),23f,82f,55f,50f,71f,57f)
                }
                pkg=="org.videolan.vlc"||name=="vlc"->{
                    badge(canvas,c("#28221D"))
                    round(canvas,18f,74f,64f,13f,5f,c("#F58A14"))
                    poly(canvas,c("#FF8C00"),44f,15f,56f,15f,73f,77f,27f,77f)
                    poly(canvas,Color.WHITE,38f,35f,62f,35f,65f,45f,35f,45f)
                    poly(canvas,Color.WHITE,32f,57f,68f,57f,71f,67f,29f,67f)
                }
                pkg=="ru.yourok.torrserve"||name.contains("torrserve")||name.contains("torserve")->{
                    badge(canvas,c("#20303E"))
                    poly(canvas,c("#64D2FF"),56f,10f,20f,57f,47f,57f,39f,90f,80f,42f,54f,42f)
                }
                pkg=="com.egron.lampan.tv"||name.contains("lampan")->{
                    badge(canvas,c("#25243A"))
                    val blue=c("#B6B8FF")
                    stroke(blue,6f);rect.set(15f,29f,85f,77f);canvas.drawRoundRect(rect,10f,10f,p);p.style=Paint.Style.FILL
                    poly(canvas,blue,41f,41f,41f,65f,63f,53f)
                    line(canvas,blue,6f,40f,20f,50f,29f,60f,20f)
                }
                name=="lampa"->{
                    badge(canvas,c("#202832"));stroke(Color.WHITE,5f)
                    for(radius in listOf(34f,23f,12f))canvas.drawCircle(50f,50f,radius,p)
                    p.style=Paint.Style.FILL
                }
                name.contains("rutube")->{
                    badge(canvas,c("#242A34"))
                    mark(canvas,"R",60f);circle(canvas,76f,22f,6f,c("#FF3B4E"))
                }
                name.equals("kion",true)||name.contains("кион")->{
                    badge(canvas,c("#622398"));mark(canvas,"KION",29f)
                }
                name.contains("rustore")->{
                    badge(canvas,c("#1863E6"))
                    // Simplified store mark on a consistent single-color background.
                    round(canvas,22f,42f,16f,35f,5f,Color.WHITE)
                    round(canvas,43f,32f,16f,35f,5f,Color.WHITE)
                    round(canvas,64f,22f,16f,35f,5f,Color.WHITE)
                }
                name.contains("яндекс браузер")||name.contains("yandex browser")->{
                    badge(canvas,c("#F5F5F7"))
                    line(canvas,c("#E52836"),9f,29f,26f,50f,51f,71f,26f)
                    line(canvas,c("#E52836"),9f,50f,51f,50f,77f)
                }
                name=="галерея"||name=="gallery"->{
                    badge(canvas,c("#3275B5"));circle(canvas,68f,29f,9f,c("#F1F8FF"))
                    poly(canvas,c("#DAEFFF"),12f,78f,37f,39f,57f,61f,69f,48f,88f,78f)
                }
                name=="медиаплеер"||name=="медиапроигрыватель"||name=="media player"->{
                    badge(canvas,c("#276DC0"))
                    poly(canvas,Color.WHITE,37f,24f,37f,76f,78f,50f)
                }
                else->drawNative(canvas)
            }
        }finally{p.style=Paint.Style.FILL;canvas.restoreToCount(save)}
    }
    private fun drawNative(cv:Canvas){
        val d=native
        if(d==null){badge(cv,c("#324866"));mark(cv,name.firstOrNull()?.uppercaseChar()?.toString()?:"?",44f);return}
        if(d is AdaptiveIconDrawable){
            // Preserve the app's official foreground/background artwork without Android's circular mask.
            path.reset();rect.set(0f,0f,100f,100f);path.addRoundRect(rect,24f,24f,Path.Direction.CW)
            val save=cv.save();cv.clipPath(path)
            d.background?.let{it.setBounds(-15,-15,115,115);it.draw(cv)}
            d.foreground?.let{it.setBounds(-15,-15,115,115);it.draw(cv)}
            cv.restoreToCount(save)
        }else{
            badge(cv,c("#272E36"))
            val w=d.intrinsicWidth.coerceAtLeast(1);val h=d.intrinsicHeight.coerceAtLeast(1)
            val scale=82f/maxOf(w,h);val iw=w*scale;val ih=h*scale
            d.setBounds(((100f-iw)/2).toInt(),((100f-ih)/2).toInt(),((100f+iw)/2).toInt(),((100f+ih)/2).toInt())
            d.draw(cv)
        }
    }
}
