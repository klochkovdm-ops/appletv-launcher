package dev.airtv.launcher

import android.graphics.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream

/**
 * Viomi v7 map layout derived from Xiaomi Cloud Map Extractor by Piotr Machowski.
 * MIT notice in THIRD_PARTY_VIOMI.txt. Rendering and bounds checks are Android-specific.
 */
internal object ViomiMapDecoder{
    data class Decoded(val bitmap:Bitmap,val robotKnown:Boolean)
    private data class Point(val x:Float,val y:Float)
    private fun inflate(data:ByteArray):ByteArray{
        return InflaterInputStream(ByteArrayInputStream(data)).use{input->
            val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=12*1024*1024);out.write(buffer,0,n)}
            out.toByteArray()
        }
    }
    fun decode(data:ByteArray):Decoded{
        val raw=inflate(data)
        val b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val flags=b.int
        val id=b.getInt(b.position())
        fun skip(n:Int){require(n>=0&&n<=b.remaining());b.position(b.position()+n)}
        fun section(){require(b.int==id)}
        fun count(size:Int):Int{val n=b.int;require(n>=0&&n<=b.remaining()/size);return n}
        fun point(angle:Boolean=false):Point?{
            val x=b.float;val y=b.float
            if(angle)b.float
            return if(!x.isFinite()||!y.isFinite()||x==1100f||y==1100f)null else Point(x,y)
        }
        if(flags and 1!=0){section();skip(40)}
        require(flags and 2!=0);section();skip(8)
        val h=b.int;val w=b.int
        require(w in 1..1600&&h in 1..1600&&w.toLong()*h<=2_560_000)
        skip(20)
        val pixels=IntArray(w*h)
        val palette=intArrayOf(0xff70a6c8.toInt(),0xff91bda4.toInt(),0xffc7ac85.toInt(),0xffa39dcf.toInt(),0xff84b6b9.toInt(),0xffd4a0a9.toInt())
        var minX=w;var minY=h;var maxX=-1;var maxY=-1
        for(y in 0 until h)for(x in 0 until w){
            val p=b.get().toInt() and 255
            val ry=h-1-y
            pixels[ry*w+x]=when(p){0->0xff203643.toInt();255->0xff71879a.toInt();1->0xffd4e0e9.toInt();2->0xff526674.toInt();in 10..109->palette[((p-10)%50)%palette.size];else->0xff203643.toInt()}
            if(p!=0){minX=minOf(minX,x);maxX=maxOf(maxX,x);minY=minOf(minY,ry);maxY=maxOf(maxY,ry)}
        }
        val route=mutableListOf<Point?>()
        if(flags and 4!=0){section();skip(4);repeat(count(9)){b.get();route.add(point())}}
        var dock:Point?=null
        if(flags and 8!=0){section();dock=point(true)}
        if(flags and 16!=0){section();skip(4);repeat(count(92)){skip(92)}}
        if(flags and 32!=0){section();skip(4);repeat(count(92)){skip(92)}}
        if(flags and 64!=0){section();skip(4);point();skip(4)}
        var robot:Point?=null
        if(flags and 128!=0){section();skip(5);robot=point(true)}
        val bitmap=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888,true)
        val canvas=Canvas(bitmap)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        fun x(p:Point)=p.x*20+400
        fun y(p:Point)=h-1-(p.y*20+400)
        fun valid(p:Point)=x(p) in 0f..(w-1).toFloat()&&y(p) in 0f..(h-1).toFloat()
        paint.color=Color.WHITE;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.6f
        var prev:Point?=null
        for(p in route){if(p!=null&&valid(p)&&prev!=null&&valid(prev))canvas.drawLine(x(prev),y(prev),x(p),y(p),paint);prev=p}
        paint.style=Paint.Style.FILL
        dock?.takeIf{valid(it)}?.let{paint.color=Color.rgb(77,235,180);canvas.drawRect(x(it)-4,y(it)-4,x(it)+4,y(it)+4,paint)}
        val visibleRobot=robot?.takeIf{valid(it)}
        visibleRobot?.let{paint.color=Color.WHITE;canvas.drawCircle(x(it),y(it),5f,paint);paint.color=Color.rgb(30,53,68);canvas.drawCircle(x(it),y(it),2f,paint)}
        if(maxX<minX||maxY<minY)return Decoded(bitmap,visibleRobot!=null)
        // Crop the large empty border, keeping all known markers in the viewport.
        for(p in listOfNotNull(dock,visibleRobot).filter{valid(it)}){minX=minOf(minX,x(p).toInt());maxX=maxOf(maxX,x(p).toInt());minY=minOf(minY,y(p).toInt());maxY=maxOf(maxY,y(p).toInt())}
        val left=(minX-16).coerceAtLeast(0);val top=(minY-16).coerceAtLeast(0)
        val right=(maxX+17).coerceAtMost(w);val bottom=(maxY+17).coerceAtMost(h)
        return Decoded(Bitmap.createBitmap(bitmap,left,top,right-left,bottom-top),visibleRobot!=null)
    }
}
