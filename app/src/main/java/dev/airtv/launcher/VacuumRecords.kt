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
        val args=if(payload is JSONObject)unpack(payload.opt("arguments")?:payload.opt("argument")?:payload.opt("params")?:payload.opt("value"))?:payload else payload
        val fields=linkedMapOf<SmartSpec.Property,Any>()
        if(args is JSONArray){
            val objects=(0 until args.length()).mapNotNull{args.optJSONObject(it)}
            if(objects.size==args.length()){
                for(obj in objects){val id=obj.optInt("piid",obj.optInt("iid",obj.optInt("id",-1)));val p=r.arguments.firstOrNull{it.piid==id}?:continue
                    val value=obj.opt("value")?:continue;if(value!=JSONObject.NULL)fields[p]=value}
            }else if(args.length()==r.arguments.size){
                for((i,p) in r.arguments.withIndex()){val value=args.opt(i)?:continue;if(value!=JSONObject.NULL)fields[p]=value}
            }
        }else if(args is JSONObject){
            for(p in r.arguments){val v=args.opt(p.name)?:args.opt(p.piid.toString())?:continue;if(v!=JSONObject.NULL)fields[p]=v}
        }
        if(fields.isEmpty()||fields.keys.none{it.name in setOf("record-use-time","record-clean-area","clean-use-time","clean-area")})return null
        val start=fields.entries.firstOrNull{it.key.name=="record-start-time"}?.value?.toString()?.toLongOrNull()?:row.optLong("time")
        val detail=fields.entries.filter{(p,v)->p.name !in setOf("record-start-time","record-map-url","clean-current-map","clean-preference","map-encrypt")&&(v is Number||v is Boolean||v is String&&p.choices.isNotEmpty())}.joinToString(" · "){(p,v)->p.title+": "+text(p,v)}
        val hasMap=fields.entries.any{it.key.name=="record-map-url"&&it.value is String&&it.value.toString().isNotBlank()}
        return start.toString() to Record(date(start),detail.ifBlank{"Получен отчет"}+(if(hasMap)" · Есть ссылка на карту (декодер пока недоступен)" else ""))
    }
    private fun localSummary(d:XiaomiQrLogin.Device,local:VacuumClient?):Record?{
        if(d.model!="deerma.vacuum.a2404"||local==null)return null
        return try{
            val params=JSONArray()
            for((siid,piid) in listOf(2 to 1,7 to 22,7 to 23))
                params.put(JSONObject().put("did","$siid-$piid").put("siid",siid).put("piid",piid))
            val rows=local.genericGet(params)
            var mode:Int?=null;var minutes:Int?=null;var area:Int?=null
            for(i in 0 until rows.length()){
                val row=rows.optJSONObject(i)?:continue
                if(row.optInt("code",-1)!=0)continue
                when(row.optInt("siid") to row.optInt("piid")){
                    2 to 1->mode=row.optInt("value",-1).takeIf{it>=0}
                    7 to 22->minutes=row.optInt("value",-1).takeIf{it>=0}
                    7 to 23->area=row.optInt("value",-1).takeIf{it>=0}
                }
            }
            if(minutes==null&&area==null)null else Record(
                if(mode in setOf(2,5,6,7,14))"Текущая или приостановленная уборка · Wi-Fi" else "Текущие / последние показатели · Wi-Fi",
                listOfNotNull(minutes?.let{"Продолжительность: $it мин"},area?.let{"Площадь: $it м²"}).joinToString(" · ")+" · Дата уборки не передана")
        }catch(_:Exception){null}
    }
    private fun legacyRecord(row:JSONObject):List<Pair<String,Record>>{
        val payload=unpack(row.opt("value")?:row.opt("data")?:row.opt("params")?:row)
        // Only accept named fields. The legacy Viomi array layout is not documented.
        fun collect(v:Any?,depth:Int=0):List<JSONObject>{
            if(depth>4)return emptyList()
            return when(val decoded=unpack(v)){
                is JSONObject->{
                    if(listOf("area","cleanArea","clean_area","duration","cleanTime","clean_time","cleanUseTime","clean_use_time").any{decoded.has(it)})listOf(decoded)
                    else listOf("records","list","data","result","cleanRecord").flatMap{collect(decoded.opt(it),depth+1)}
                }
                is JSONArray->(0 until decoded.length().coerceAtMost(100)).flatMap{collect(decoded.opt(it),depth+1)}
                else->emptyList()
            }
        }
        return collect(payload).mapNotNull{j->
            fun number(vararg keys:String):Double?=keys.firstNotNullOfOrNull{k->j.opt(k)?.toString()?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}}
            val begin=number("startTime","start_time","begin","cleanStartTime","clean_start_time","start")?.toLong()
                ?.let{if(it>4102444800L)it/1000 else it}?:row.optLong("time")
            if(begin !in 946684800L..4102444800L)return@mapNotNull null
            val area=number("area","cleanArea","clean_area")
            val duration=number("duration","cleanTime","clean_time","cleanUseTime","clean_use_time")
            if(area==null&&duration==null)return@mapNotNull null
            // Legacy payload units vary. Do not invent conversions without model evidence.
            val detail=listOfNotNull(area?.let{"Площадь (исходное значение): "+it},duration?.let{"Продолжительность (исходное значение): "+it}).joinToString(" · ")
            begin.toString() to Record(date(begin),detail)
        }
    }
    fun history(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition,local:VacuumClient?,auto:Boolean):Result{
        val summary=if(auto)localSummary(d,local) else null
        val found=linkedMapOf<String,Record>()
        val diagnostic=mutableListOf<String>()
        val client=XiaomiQrLogin()
        var successful=0;var raw=0
        fun query(key:String,type:String,decode:(JSONObject)->List<Pair<String,Record>>,rawApi:Boolean=false):Boolean{
            return try{
                val rows=client.deviceHistory(d.session,key,type,rawApi)
                successful++;raw+=rows.length()
                var decoded=0
                for(i in 0 until rows.length()){
                    val row=rows.optJSONObject(i)?:continue
                    for(item in decode(row)){found[item.first]=item.second;decoded++}
                }
                diagnostic.add((if(rawApi)"raw " else "")+"$type $key: "+rows.length()+" / распознано "+decoded)
                decoded>0
            }catch(e:Exception){
                val detail=if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else e.javaClass.simpleName
                diagnostic.add((if(rawApi)"raw " else "")+"$type $key: "+detail);false
            }
        }
        for(report in spec.reports.take(6)){
            val key=report.siid.toString()+"."+report.eiid
            val decode: (JSONObject) -> List<Pair<String, Record>> = { row -> listOfNotNull(eventRecord(row, report)) }
            // MIoT event identifiers are siid.eiid, without the event prefix.
            if(!query(key,"event",decode))query("event."+key,"event",decode)
        }
        if(d.model=="viomi.vacuum.v7"){
            query("cleanRecord","event",::legacyRecord)
            if(found.isEmpty())query("cleanRecord","prop",::legacyRecord)
            // The plugin SDK exposes stored reports separately from property/event history.
            if(found.isEmpty())query("cleanRecord","store",::legacyRecord,true)
            if(found.isEmpty())query("clean_record","store",::legacyRecord,true)
            if(found.isEmpty()){
                try{
                    val log=client.deviceLog(d.session)
                    val candidates=linkedSetOf<String>()
                    var matched=0
                    for(i in 0 until log.length()){
                        val row=log.optJSONObject(i)?:continue
                        val key=row.optString("key",row.optString("name"))
                        // Only inspect cleaning record keys; never expose raw payloads or credentials.
                        if(!key.matches(Regex("[A-Za-z0-9_.-]{1,64}")))continue
                        val normalized=key.lowercase(Locale.ROOT).replace(Regex("[^a-z]"),"")
                        if(!(normalized.contains("clean")&&(normalized.contains("record")||normalized.contains("history")||normalized.contains("report"))))continue
                        candidates.add(key)
                        for(item in legacyRecord(row)){found[item.first]=item.second;matched++}
                    }
                    diagnostic.add("Журнал: "+log.length()+" / записей уборки "+matched)
                    successful++
                    for(key in candidates.filter{it!="cleanRecord"&&it!="clean_record"}.take(3)){
                        if(found.isNotEmpty())break
                        if(!query(key,"store",::legacyRecord,true))query(key,"event",::legacyRecord)
                    }
                }catch(e:Exception){
                    diagnostic.add("Журнал: "+(if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else e.javaClass.simpleName))
                }
            }
        }
        val records=found.entries.sortedByDescending{it.key.toLongOrNull()?:0L}.map{it.value}
        val note=when{
            records.isNotEmpty()->"История из Xiaomi Home · "+records.size+" записей за 90 дней"
            raw>0->"Облако вернуло записи ("+raw+"), но формат пока не распознан"
            successful==0&&diagnostic.isNotEmpty()->"Не удалось получить облачную историю"
            diagnostic.isEmpty()->"Модель не публикует стандартные события истории"
            else->"Записи уборок не найдены через доступные методы Xiaomi"
        }+(if(summary!=null)" · локальные показатели доступны" else "")
        val details=listOfNotNull(summary)+records+listOf(Record("Диагностика · "+d.region.uppercase(Locale.ROOT),
            diagnostic.joinToString("\n").ifBlank{"Нет поддерживаемых запросов истории"}))
        return Result(note,details)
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
