package dev.airtv.launcher

import android.content.Context
import android.graphics.*
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object VacuumRecords{
    data class Record(val title:String,val detail:String)
    data class Point(val x:Double,val y:Double)
    data class Result(val note:String,val records:List<Record> = emptyList(),val points:List<Point> = emptyList(),val floor:Bitmap?=null)
    private fun unpack(v:Any?,depth:Int=0):Any?{
        if(depth>4||v==null||v==JSONObject.NULL)return null
        if(v is String){
            if(v.length>2*1024*1024)return null
            val t=v.trim()
            if(t.startsWith("[")||t.startsWith("{")||t.startsWith("\""))return try{unpack(JSONTokener(t).nextValue(),depth+1)}catch(_:Exception){v}
        }
        if(v is JSONArray&&v.length()==1){
            val child=unpack(v.opt(0),depth+1)
            if(child is JSONArray||child is JSONObject)return child
        }
        return v
    }
    private fun date(seconds:Long)=if(seconds in 946684800L..4102444800L)SimpleDateFormat("dd.MM.yyyy HH:mm",Locale("ru")).format(Date(seconds*1000)) else "Дата неизвестна"
    private fun text(p:SmartSpec.Property,v:Any):String{
        val n=(v as? Number)?.toDouble()
        val enum=p.choices.firstOrNull{it.value==v||(n!=null&&it.value is Number&&it.value.toDouble()==n)}
        if(enum!=null)return enum.title
        if(p.name=="record-start-time"&&n!=null)return date(n.toLong())
        if(p.name=="record-use-time"&&n!=null)return (n.toLong()/60).toString()+" мин "+(n.toLong()%60)+" с"
        if(p.name=="record-clean-area"&&n!=null)return v.toString()+" м²"
        if(v is Boolean)return if(v)"Да" else "Нет"
        return v.toString().take(100)
    }
    private fun eventRecord(row:JSONObject,r:SmartSpec.Report):Pair<String,Record>?{
        val payload=unpack(row.opt("value"))
        val args=if(payload is JSONObject)unpack(payload.opt("arguments")?:payload.opt("argument")?:payload.opt("params"))?:payload else payload
        val fields=linkedMapOf<SmartSpec.Property,Any>()
        if(args is JSONArray){
            val objects=(0 until args.length()).mapNotNull{args.optJSONObject(it)}
            if(objects.size==args.length()){
                for(obj in objects){val id=obj.optInt("piid",obj.optInt("iid",-1));val p=r.arguments.firstOrNull{it.piid==id}?:continue
                    val value=obj.opt("value")?:continue;if(value!=JSONObject.NULL)fields[p]=value}
            }else if(args.length()==r.arguments.size){
                for((i,p) in r.arguments.withIndex()){val value=args.opt(i)?:continue;if(value!=JSONObject.NULL)fields[p]=value}
            }
        }else if(args is JSONObject){
            for(p in r.arguments){val v=args.opt(p.name)?:args.opt(p.piid.toString())?:continue;if(v!=JSONObject.NULL)fields[p]=v}
        }
        if(fields.isEmpty())return null
        val start=fields.entries.firstOrNull{it.key.name=="record-start-time"}?.value?.toString()?.toLongOrNull()?:row.optLong("time")
        val detail=fields.entries.filter{(p,v)->p.name !in setOf("record-start-time","record-map-url","clean-current-map","clean-preference","map-encrypt")&&(v is Number||v is Boolean||v is String&&p.choices.isNotEmpty())}.joinToString(" · "){(p,v)->p.title+": "+text(p,v)}
        val hasMap=fields.entries.any{it.key.name=="record-map-url"&&it.value is String&&it.value.toString().isNotBlank()}
        return start.toString() to Record(date(start),detail.ifBlank{"Получен отчет"}+(if(hasMap)" · Есть ссылка на карту (декодер пока недоступен)" else ""))
    }
    fun history(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition):Result{
        if(spec.reports.isEmpty())return Result("Для модели "+d.model+" стандартный отчет уборки не найден. Нужен адаптер ее формата.")
        val found=linkedMapOf<String,Record>();var successful=0;var raw=0;var lastError=""
        val client=XiaomiQrLogin()
        for(report in spec.reports.take(6)){
            try{
                val rows=client.deviceHistory(d.session,"event."+report.siid+"."+report.eiid,"event")
                successful++;raw+=rows.length()
                for(i in 0 until rows.length()){
                    val row=rows.optJSONObject(i)?:continue
                    val item=eventRecord(row,report)?:continue
                    found[item.first]=item.second
                }
            }catch(e:Exception){lastError=if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else e.javaClass.simpleName}
        }
        val records=found.entries.sortedByDescending{it.key.toLongOrNull()?:0L}.map{it.value}
        return Result(when{
            records.isNotEmpty()->"Отчеты Xiaomi за последние 90 дней · "+records.size
            successful==0->"Не удалось получить историю · "+lastError
            raw>0->"Получено отчетов: "+raw+"; формат пока не распознан · "+d.model
            else->"Облако не вернуло отчеты за последние 90 дней · "+d.model
        },records)
    }
    fun map(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition,local:VacuumClient?,auto:Boolean):Result{
        if(d.model=="viomi.vacuum.v7"){
            val bytes=XiaomiQrLogin().viomiMap(d.session)
            val parsed=try{ViomiMapDecoder.decode(bytes)}catch(_:Exception){return Result("Viomi: файл получен ("+bytes.size+" байт), но структура карты не распознана")}
            return Result("Последняя карта из облака Xiaomi · "+java.text.SimpleDateFormat("HH:mm:ss",Locale("ru")).format(Date())+
                (if(parsed.robotKnown)" · положение робота из файла" else " · положение робота не передано"),floor=parsed.bitmap)
        }
        val props=spec.mapProperties.filter{it.name in setOf("cur-cleaning-path","map-list","vacuum-position","robot-position","map-data","map-image","map-url","map-obj-name","trajectory-obj-name")}
        if(props.isEmpty())return Result("В стандартной спецификации нет читаемых данных карты · "+d.model+". Нужен адаптер модели.")
        fun read(lan:Boolean):JSONArray{
            val params=JSONArray()
            for(p in props.take(12))params.put(JSONObject().put("did",if(lan)"${p.siid}-${p.piid}" else d.session.did).put("siid",p.siid).put("piid",p.piid))
            return if(lan)requireNotNull(local).genericGet(params) else XiaomiQrLogin().genericGet(d.session,params)
        }
        val response=if(auto&&local!=null)try{val a=read(true);if((0 until a.length()).none{a.optJSONObject(it)?.optInt("code",-1)==0})read(false) else a}catch(_:Exception){read(false)} else read(false)
        val rows=mutableListOf<Record>();val points=mutableListOf<Point>()
        for(i in 0 until response.length()){
            val item=response.optJSONObject(i)?:continue
            val p=props.firstOrNull{it.siid==item.optInt("siid")&&it.piid==item.optInt("piid")}?:continue
            if(item.optInt("code",-1)!=0)continue
            val v=unpack(item.opt("value"))?:continue
            if(d.model=="deerma.vacuum.a2404"&&p.name=="cur-cleaning-path"&&v is JSONArray&&v.length()>=5&&(v.length()-1)%4==0){
                for(n in 1 until v.length()-3 step 4){
                    val x=v.optDouble(n);val y=v.optDouble(n+1)
                    if(x.isFinite()&&y.isFinite())points.add(Point(x,y))
                }
            }
            if(p.name=="map-list"&&v is JSONArray){
                for(n in 0 until v.length()){val j=v.optJSONObject(n)?:continue;rows.add(Record(j.optString("name","Карта"),if(j.optBoolean("cur"))"Текущая карта" else "Сохраненная карта"))}
            }else if(p.name!="cur-cleaning-path")rows.add(Record(p.title,"Данные получены; формат карты требует отдельного декодера"))
        }
        return Result(if(points.isNotEmpty())"Координаты маршрута получены. План помещения пока не декодирован." else "План помещения не декодирован · "+d.model+". Маршрут может быть пустым вне уборки.",rows,points)
    }
    class RouteView(context:Context,private val points:List<Point>):View(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas)
            canvas.drawColor(Color.rgb(32,54,67))
            if(points.isEmpty())return
            val minX=points.minOf{it.x};val maxX=points.maxOf{it.x};val minY=points.minOf{it.y};val maxY=points.maxOf{it.y}
            val scale=minOf((width-48).coerceAtLeast(1)/(maxX-minX).coerceAtLeast(.1),(height-48).coerceAtLeast(1)/(maxY-minY).coerceAtLeast(.1))
            fun x(p:Point)=(width/2.0+(p.x-(minX+maxX)/2)*scale).toFloat()
            fun y(p:Point)=(height/2.0-(p.y-(minY+maxY)/2)*scale).toFloat()
            paint.color=Color.rgb(125,215,252);paint.style=Paint.Style.STROKE;paint.strokeWidth=3f
            val path=Path();for((i,p) in points.withIndex()){if(i==0)path.moveTo(x(p),y(p)) else path.lineTo(x(p),y(p))}
            canvas.drawPath(path,paint)
            paint.style=Paint.Style.FILL;paint.color=Color.WHITE;canvas.drawCircle(x(points.last()),y(points.last()),8f,paint)
        }
    }
}
