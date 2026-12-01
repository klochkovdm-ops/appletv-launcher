package dev.airtv.launcher

import android.util.JsonReader
import android.util.JsonToken
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import org.json.JSONArray

internal object SmartSpec{
    data class Choice(val value:Any,val title:String)
    data class Property(val service:String,val name:String,val title:String,val siid:Int,val piid:Int,val format:String,val readable:Boolean,val writable:Boolean,val unit:String,val choices:List<Choice>,val range:List<Double>)
    data class Action(val service:String,val name:String,val title:String,val siid:Int,val aiid:Int)
    data class Definition(val properties:List<Property>,val actions:List<Action>)
    private val models=mutableMapOf<String,String>()
    private val cache=mutableMapOf<String,Definition>()
    private val labels=mapOf("on" to "Питание","status" to "Состояние","battery-level" to "Заряд","charging-state" to "Зарядка","mode" to "Режим","fan-level" to "Скорость вентилятора","speed-level" to "Скорость","brightness" to "Яркость","color-temperature" to "Температура света","pm2.5-density" to "PM2.5","pm10-density" to "PM10","relative-humidity" to "Влажность","temperature" to "Температура","filter-life-level" to "Ресурс фильтра","filter-left-time" to "Остаток ресурса фильтра","motor-speed" to "Обороты","target-temperature" to "Заданная температура","start-sweep" to "Начать уборку","stop-sweeping" to "Остановить уборку","pause-sweeping" to "Пауза","start-charge" to "На базу","start-sweeping" to "Начать уборку","continue-sweep" to "Продолжить уборку")
    private val safeServices=setOf("air-purifier","fan","light","ambient-light","vacuum","robot-cleaner","battery","environment","filter","filter-2","air-quality-monitor")
    private val safeProperties=setOf("on","mode","fan-level","speed-level","brightness","color-temperature","suction-level","water-level","target-humidity","horizontal-swing","vertical-swing")
    private val safeActions=setOf("start-sweep","start-sweeping","stop-sweeping","stop-sweep","pause-sweeping","pause-sweep","continue-sweep","start-charge","start-mop","start-vacuum","start-vacuum-and-mop","start-clean","stop-clean","return-to-dock","start-dust-collection")
    private fun kind(type:String)=type.split(':').getOrNull(3).orEmpty()
    private fun title(item:JSONObject,name:String)=labels[name]?:item.optString("description",name).ifBlank{name}
    private fun validUrn(s:String)=s.startsWith("urn:miot-spec-v2:device:")&&s.length<250&&s.matches(Regex("[a-zA-Z0-9:_-]+"))
    private fun <T> request(path:String,consume:(java.io.InputStream)->T):T{
        val c=URL("https://miot-spec.org/miot-spec-v2/"+path).openConnection() as HttpsURLConnection
        c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=20000
        try{check(c.responseCode==200){"MIoT Spec HTTP "+c.responseCode};return c.inputStream.use(consume)}
        finally{c.disconnect()}
    }
    private fun resolve(model:String):String{
        models[model]?.let{return it}
        var selected="";var version=-1;var released=false
        request("instances?status=all"){input->
            JsonReader(input.reader(Charsets.UTF_8)).use{r->
                r.beginObject()
                while(r.hasNext()){
                    if(r.nextName()!="instances"){r.skipValue();continue}
                    r.beginArray()
                    while(r.hasNext()){
                        var m="";var t="";var v=0;var state=""
                        r.beginObject()
                        while(r.hasNext()){
                            when(r.nextName()){
                                "model"->m=if(r.peek()==JsonToken.STRING)r.nextString() else {r.skipValue();""}
                                "type"->t=if(r.peek()==JsonToken.STRING)r.nextString() else {r.skipValue();""}
                                "version"->v=if(r.peek()==JsonToken.NUMBER||r.peek()==JsonToken.STRING)r.nextString().toIntOrNull()?:0 else {r.skipValue();0}
                                "status"->state=if(r.peek()==JsonToken.STRING)r.nextString() else {r.skipValue();""}
                                else->r.skipValue()
                            }
                        }
                        r.endObject()
                        val isReleased=state=="released"
                        if(m==model&&validUrn(t)&&((isReleased&&!released)||(isReleased==released&&v>=version))){selected=t;version=v;released=isReleased}
                    }
                    r.endArray()
                }
                r.endObject()
            }
        }
        check(selected.isNotBlank()){"Для модели нет публичной MIoT-спецификации"}
        models[model]=selected
        return selected
    }
    fun load(d:XiaomiQrLogin.Device):Definition{
        val urn=if(validUrn(d.type))d.type else resolve(d.model)
        cache[urn]?.let{return it}
        val j=request("instance?type="+URLEncoder.encode(urn,"UTF-8")){input->
            val bytes=input.readNBytes(2*1024*1024+1)
            check(bytes.size<=2*1024*1024){"Спецификация слишком большая"}
            JSONObject(String(bytes,Charsets.UTF_8))
        }
        check(j.optString("type")==urn){"Спецификация не соответствует устройству"}
        val props=mutableListOf<Property>()
        val actions=mutableListOf<Action>()
        val services=j.optJSONArray("services")?:JSONArray()
        for(i in 0 until services.length()){
            val s=services.optJSONObject(i)?:continue
            val service=kind(s.optString("type"));val siid=s.optInt("iid")
            if(service=="device-information"||siid<=0)continue
            val ps=s.optJSONArray("properties")?:JSONArray()
            for(n in 0 until ps.length()){
                val p=ps.optJSONObject(n)?:continue
                val name=kind(p.optString("type"));val piid=p.optInt("iid");val format=p.optString("format")
                if(piid<=0||format !in setOf("bool","uint8","uint16","uint32","uint64","int8","int16","int32","int64","float","double"))continue
                val access=p.optJSONArray("access")?:JSONArray()
                val a=(0 until access.length()).map{access.optString(it)}.toSet()
                val values=p.optJSONArray("value-list")?:JSONArray()
                val choices=(0 until values.length()).mapNotNull{idx->
                    val item=values.optJSONObject(idx)?:return@mapNotNull null
                    val value=item.opt("value")?:return@mapNotNull null
                    if(value !is Number&&value !is Boolean)return@mapNotNull null
                    Choice(value,item.optString("description",value.toString()))
                }
                val bounds=p.optJSONArray("value-range")?:JSONArray()
                val range=if(bounds.length()==3)(0..2).map{bounds.optDouble(it,Double.NaN)}.takeIf{it.all{n->n.isFinite()}&&it[2]>0&&it[0]<=it[1]}.orEmpty() else emptyList()
                val writable="write" in a&&service in safeServices&&name in safeProperties&&(format=="bool"||choices.isNotEmpty()||range.isNotEmpty())
                if("read" in a||writable)props.add(Property(service,name,title(p,name),siid,piid,format,"read" in a,writable,p.optString("unit"),choices,range))
            }
            val aa=s.optJSONArray("actions")?:JSONArray()
            for(n in 0 until aa.length()){
                val a=aa.optJSONObject(n)?:continue
                val name=kind(a.optString("type"));val aiid=a.optInt("iid")
                if(aiid>0&&service in safeServices&&name in safeActions&&a.has("in")&&(a.optJSONArray("in")?.length()?:-1)==0)
                    actions.add(Action(service,name,title(a,name),siid,aiid))
            }
        }
        return Definition(props,actions).also{cache[urn]=it}
    }
}
