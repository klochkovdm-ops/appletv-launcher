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
    data class Report(val siid:Int,val eiid:Int,val arguments:List<Property>)
    data class Definition(val properties:List<Property>,val actions:List<Action>,val reports:List<Report> = emptyList(),val mapProperties:List<Property> = emptyList(),val serviceTitles:Map<String,String> = emptyMap())
    private val models=mutableMapOf<String,String>()
    private val cache=mutableMapOf<String,Definition>()
    private val labels=mapOf("on" to "Питание","status" to "Состояние","battery-level" to "Заряд","charging-state" to "Зарядка","mode" to "Режим","fan-level" to "Скорость вентилятора","speed-level" to "Скорость","brightness" to "Яркость","color-temperature" to "Температура света","pm2.5-density" to "PM2.5","pm10-density" to "PM10","relative-humidity" to "Влажность","temperature" to "Температура","filter-life-level" to "Ресурс фильтра","filter-left-time" to "Остаток ресурса фильтра","motor-speed" to "Обороты","target-temperature" to "Заданная температура","start-sweep" to "Начать уборку","stop-sweeping" to "Остановить уборку","pause-sweeping" to "Пауза","start-charge" to "На базу","start-sweeping" to "Начать уборку","continue-sweep" to "Продолжить уборку")
    private val safeServices=setOf("air-purifier","fan","light","ambient-light","vacuum","robot-cleaner","battery","environment","filter","filter-2","air-quality-monitor")
    private val safeProperties=setOf("on","mode","fan-level","speed-level","brightness","color-temperature","suction-level","water-level","target-humidity","horizontal-swing","vertical-swing")
    private val safeActions=setOf("start-only-sweep","start-sweep-mop","start-sweep","start-sweeping","stop-sweeping","stop-sweep","pause-sweeping","pause-sweep","continue-sweep","start-charge","start-mop","start-vacuum","start-vacuum-and-mop","start-clean","stop-clean","return-to-dock","start-dust-collection")
    private fun kind(type:String)=type.split(':').getOrNull(3).orEmpty()
    private val extraLabels=mapOf("fault" to "Код ошибки","sweep-type" to "Способ уборки","repeat-state" to "Двойная уборка","door-state" to "Тип контейнера","cloth-state" to "Салфетки","suction-state" to "Мощность всасывания","water-state" to "Подача воды","mop-route" to "Траектория мойки","side-brush-life" to "Ресурс боковой щетки","side-brush-hours" to "Боковая щетка, остаток","main-brush-life" to "Ресурс основной щетки","main-brush-hours" to "Основная щетка, остаток","hypa-life" to "Ресурс HEPA-фильтра","hypa-hours" to "HEPA-фильтр, остаток","mop-life" to "Ресурс салфеток","mop-hours" to "Салфетки, остаток","time-zone" to "Часовой пояс","cleaning-time" to "Время уборки","cleaning-area" to "Площадь уборки","dirt-recognize" to "Распознавание загрязнений","pet-recognize" to "Распознавание животных","ai-recognize" to "Умное распознавание","carpet-booster" to "Усиление на коврах","tank-shake" to "Вибрация бака","electrolysis" to "Электролиз воды","shake-shift" to "Уровень вибрации","air-dry" to "Сушка в тихие часы","map-encrypt" to "Шифрование карты","auto-dust-arrest" to "Автоматическое опорожнение","back-wash" to "Промывка салфеток","child-lock" to "Блокировка от детей","mop-edge-switch" to "Выдвижение салфетки у стен","mop-edge-frequency" to "Частота уборки у стен","clean-brush-switch" to "Самоочистка щетки","clean-brush-freq" to "Частота очистки щетки","dust-frequency" to "Частота опорожнения","dust-bag" to "Пылесборник","back-wash-type" to "Периодичность промывки","remember-state" to "Сохранение карт","cur-map-id" to "Текущая карта","map-num" to "Количество карт","build-map" to "Построение карты","has-new-map" to "Новая карта","dnd-enable" to "Не беспокоить","dnd-start-hour" to "Начало тихого режима, час","dnd-start-minute" to "Начало тихого режима, минута","dnd-end-hour" to "Конец тихого режима, час","dnd-end-minute" to "Конец тихого режима, минута","dnd-timezone" to "Часовой пояс тихого режима","alarm" to "Звуковые сигналы","volume" to "Громкость","start-only-sweep" to "Сухая уборка","start-sweep-mop" to "Сухая и влажная уборка","start-mop" to "Влажная уборка","cur-cleaning-path" to "Маршрут уборки","vacuum-position" to "Положение робота","record-start-time" to "Начало уборки","record-use-time" to "Продолжительность","record-clean-area" to "Площадь","record-map-url" to "Карта уборки","record-task-status" to "Результат уборки","record-clean-mode" to "Тип уборки","record-clean-way" to "Режим уборки","clean-current-map" to "Карта","map-list" to "Сохраненные карты","clean-record" to "История уборок","cloud-clean-record" to "Облачная история","map-obj-name" to "Файл карты","trajectory-obj-name" to "Файл маршрута")
    private val choicesRu=mapOf("close" to "Выкл.","open" to "Вкл.","off" to "Выкл.","on" to "Вкл.","disable" to "Выкл.","enable" to "Вкл.","false" to "Нет","true" to "Да","silent" to "Тихий","standard" to "Стандартный","normal" to "Нормальный","medium" to "Средний","mid" to "Средний","low" to "Низкий","high" to "Высокий","hig" to "Высокий","turbo" to "Турбо","auto" to "Автоматический","none" to "Нет","exist" to "Установлены","dustbox" to "Пылесборник","waterbox" to "Бак воды","twoinone" to "Комбинированный","full" to "Заполнен","finish" to "Завершено","app stop" to "Остановлено из приложения","button stop" to "Остановлено кнопкой","abnormal" to "Ошибка","sweep" to "Сухая уборка","sweep mop" to "Сухая и влажная уборка","mop" to "Влажная уборка","mopping" to "Влажная уборка","pause" to "Пауза","start" to "Запуск","stop" to "Остановка","area" to "По площади","time" to "По времени","room" to "По комнатам","every time" to "Каждый раз","every other time" to "Через раз","every third time" to "Каждый третий раз","every two times" to "Каждый второй раз","every three times" to "Каждый третий раз","without map to save" to "Нет новой карты","wait to rename map" to "Ожидает сохранения","build" to "Построение","clean" to "Уборка","idle" to "Ожидание","charging" to "Зарядка","cleaning" to "Уборка","sleeping" to "Спит","returning" to "Возвращение на базу")
    private val x70Status=listOf("Спит","Ожидание","Пауза","Возвращается на базу","Заряжается","Сухая уборка","Сухая и влажная уборка","Влажная уборка","Обновление","Промывка салфеток","Сушка","Опорожнение пылесборника","Возврат для подзарядки","Подзарядка","Сначала сухая, затем влажная","Построение карты")
    private fun title(item:JSONObject,name:String)=labels[name]?:extraLabels[name]?:item.optString("description",name).ifBlank{name}
    private fun translation(urn:String):Map<String,String>{
        return try{
            request("/instance/v2/multiLanguage?urn="+URLEncoder.encode(urn,"UTF-8")){input->
                val j=JSONObject(String(input.readNBytes(2*1024*1024),Charsets.UTF_8)).optJSONObject("data")
                val ru=j?.optJSONObject("ru")?:j?.optJSONObject("ru_RU")?:JSONObject()
                ru.keys().asSequence().associateWith{ru.optString(it)}.filterValues{it.isNotBlank()}
            }
        }catch(_:Exception){emptyMap()}
    }
    private fun tag(s:Int,kind:String="",i:Int=0)= "service:"+s.toString().padStart(3,'0')+(if(kind.isBlank())"" else ":"+kind+":"+i.toString().padStart(3,'0'))
    private val mapNames=setOf("cur-cleaning-path","vacuum-position","robot-position","map-list","map-data","map-image","map-url","map-obj-name","trajectory-obj-name","clean-record","cloud-clean-record","cleaning-history","cleaning-record","record-map-url","map-file","map-object-name")
    private fun validUrn(s:String)=s.startsWith("urn:miot-spec-v2:device:")&&s.length<250&&s.matches(Regex("[a-zA-Z0-9:_-]+"))
    private fun <T> request(path:String,consume:(java.io.InputStream)->T):T{
        val c=URL("https://miot-spec.org"+(if(path.startsWith("/"))path else "/miot-spec-v2/"+path)).openConnection() as HttpsURLConnection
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
        val tr=translation(urn)
        val props=mutableListOf<Property>()
        val mapProps=mutableListOf<Property>()
        val reports=mutableListOf<Report>()
        val serviceTitles=mutableMapOf<String,String>()
        val actions=mutableListOf<Action>()
        val services=j.optJSONArray("services")?:JSONArray()
        for(i in 0 until services.length()){
            val s=services.optJSONObject(i)?:continue
            val service=kind(s.optString("type"));val siid=s.optInt("iid")
            if(service=="device-information"||siid<=0)continue
            serviceTitles[service]=tr[tag(siid)]?:when(service){"vacuum"->"Уборка";"battery"->"Аккумулятор";"alarm"->"Звуки";"map","vacuum-map"->"Карты";"disturb","no-disturb"->"Не беспокоить";"custom-service","vacuum-extend","vacuum-extension","vacuum-setting"->"Настройки пылесоса";else->s.optString("description",service)}
            val allProps=mutableListOf<Property>()
            val ps=s.optJSONArray("properties")?:JSONArray()
            for(n in 0 until ps.length()){
                val p=ps.optJSONObject(n)?:continue
                val name=kind(p.optString("type"));val piid=p.optInt("iid");val format=p.optString("format")
                if(piid<=0)continue
                val numeric=format in setOf("bool","uint8","uint16","uint32","uint64","int8","int16","int32","int64","float","double")
                val access=p.optJSONArray("access")?:JSONArray()
                val a=(0 until access.length()).map{access.optString(it)}.toSet()
                val values=p.optJSONArray("value-list")?:JSONArray()
                val choices=(0 until values.length()).mapNotNull{idx->
                    val item=values.optJSONObject(idx)?:return@mapNotNull null
                    val value=item.opt("value")?:return@mapNotNull null
                    if(value !is Number&&value !is Boolean)return@mapNotNull null
                    val original=item.optString("description",value.toString())
                    val t=if(d.model=="deerma.vacuum.a2404"&&service=="vacuum"&&name=="status"&&value is Number)x70Status.getOrNull(value.toInt()) else null
                    Choice(value,t?:tr[tag(siid,"property",piid)+":valuelist:"+idx.toString().padStart(3,'0')]?:choicesRu[original.lowercase(java.util.Locale.ROOT)]?:original)
                }
                val bounds=p.optJSONArray("value-range")?:JSONArray()
                val range=if(bounds.length()==3)(0..2).map{bounds.optDouble(it,Double.NaN)}.takeIf{it.all{n->n.isFinite()}&&it[2]>0&&it[0]<=it[1]}.orEmpty() else emptyList()
                val writable="write" in a&&service in safeServices&&name in safeProperties&&(format=="bool"||choices.isNotEmpty()||range.isNotEmpty())
                val unit=p.optString("unit").ifBlank{if(d.model=="deerma.vacuum.a2404"&&name=="cleaning-time")"minutes" else if(d.model=="deerma.vacuum.a2404"&&name=="cleaning-area")"square-meter" else ""}
                val prop=Property(service,name,labels[name]?:extraLabels[name]?:tr[tag(siid,"property",piid)]?:title(p,name),siid,piid,format,"read" in a,writable,unit,choices,range)
                allProps.add(prop)
                if(name in mapNames&&prop.readable)mapProps.add(prop)
                if(numeric&&("read" in a||writable)&&name !in mapNames)props.add(prop)
            }
            val events=s.optJSONArray("events")?:JSONArray()
            for(n in 0 until events.length()){
                val e=events.optJSONObject(n)?:continue
                val name=kind(e.optString("type"));val eiid=e.optInt("iid")
                if(eiid<=0||name !in setOf("clean-end","clean-end-ii","cleaning-completed","cleaning-finished","cleaning-record","clean-record","cleaning-report","cleaning-history","clean-complete"))continue
                val args=e.optJSONArray("arguments")?:e.optJSONArray("argument")?:JSONArray()
                val fields=(0 until args.length()).mapNotNull{idx->allProps.firstOrNull{it.piid==args.optInt(idx)}}
                if(fields.isNotEmpty())reports.add(Report(siid,eiid,fields))
            }
            val aa=s.optJSONArray("actions")?:JSONArray()
            for(n in 0 until aa.length()){
                val a=aa.optJSONObject(n)?:continue
                val name=kind(a.optString("type"));val aiid=a.optInt("iid")
                if(aiid>0&&service in safeServices&&name in safeActions&&a.has("in")&&(a.optJSONArray("in")?.length()?:-1)==0)
                    actions.add(Action(service,name,extraLabels[name]?:labels[name]?:tr[tag(siid,"action",aiid)]?:title(a,name),siid,aiid))
            }
        }
        return Definition(props,actions,reports,mapProps,serviceTitles).also{cache[urn]=it}
    }
}
