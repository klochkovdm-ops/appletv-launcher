package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.InputType
import org.json.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors
import kotlin.math.pow
import kotlin.math.round

class TuyaActivity:Activity(){
    companion object{
        internal fun category(s:String)=when(s){"wk","wkf","qn"->"Термостат";"cz","pc","kg"->"Розетка / питание";"dj","dd","dc","fwd"->"Освещение";"wnykq","ykq","infrared"->"ИК-пульт";else->"Устройство"}
    }
    private val store by lazy{TuyaStore(this)}
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var generation=0
    private var busy=false
    private var current:String?=null
    private var advanced=false
    private var lastDevice:JSONObject?=null
    private var lastSpec:JSONObject?=null
    private lateinit var content:LinearLayout
    private lateinit var status:TextView
    private var loginDialog:AlertDialog?=null
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun c(s:String)=Color.parseColor(s)
    private fun text(s:String,n:Int)=TextView(this).apply{text=s;textSize=n.toFloat();setTextColor(Color.WHITE)}
    private fun background(f:Boolean)=AirDesign.card(this,f)
    private fun card(title:String,sub:String="",enabled:Boolean=true,action:()->Unit):View{
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(8),dp(12),dp(8));isFocusable=enabled;isClickable=enabled;background=background(false)}
        val a=text(title,17).apply{maxLines=2};val b=text(sub,12).apply{maxLines=3}
        box.addView(a);if(sub.isNotBlank())box.addView(b)
        box.setOnFocusChangeListener{_,f->box.background=background(f);a.setTextColor(Color.WHITE);b.setTextColor(c("#B3C9D7"))}
        if(enabled)box.setOnClickListener{action()}
        return box
    }
    private fun row(vararg views:View){val l=LinearLayout(this);for(v in views)l.addView(v,LinearLayout.LayoutParams(0,dp(82),1f).apply{setMargins(dp(4),dp(4),dp(4),dp(4))});content.addView(l)}
    private fun rows(views:List<View>){for(chunk in views.chunked(3)){val p=chunk.toMutableList();while(p.size<3)p.add(View(this));row(*p.toTypedArray())}}
    private fun frame(title:String,note:String){
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(30),dp(20),dp(30),dp(16));background=AirDesign.wallpaper()}
        root.addView(text(title,28).apply{typeface=android.graphics.Typeface.DEFAULT_BOLD});status=text(note,14);root.addView(status)
        val scroll=ScrollView(this).apply{isFillViewport=true;isFocusable=false};content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.decorView.systemUiVisibility=5894
        val id=intent.getStringExtra("device")
        if(intent.getBooleanExtra("scenes",false)&&store.session()!=null)scenes() else if(id!=null&&store.session()!=null)open(id) else home()
    }
    private fun valid(id:Int)=id==generation&&!isFinishing&&!isDestroyed
    private fun error(e:Exception)=if(e is TuyaClient.Failure)e.message.orEmpty() else e.javaClass.simpleName
    private fun home(note:String=""){
        generation++;busy=false;current=null;advanced=false
        val saved=store.devices()
        frame("Smart Life / Tuya",note.ifBlank{if(store.session()==null)"Подключите аккаунт по QR-коду" else "Облачное подключение · "+saved.length()+" устройств"})
        row(card("Подключить аккаунт",if(store.rememberedCode()!=null)"Вход по QR" else "Первый вход · код и QR"){login()},card("Обновить","Список устройств",store.session()!=null){refresh()},card("← Назад","Умный дом"){finish()})
        rows((0 until saved.length()).mapNotNull{saved.optJSONObject(it)}.map{d->card(d.optString("name"),category(d.optString("category"))){open(d.optString("id"))}})
        row(card("Сценарии Smart Life","В том числе команды ИК-пульта",store.session()!=null){scenes()},card("Отключить","Удалить сохраненную сессию",store.session()!=null){AlertDialog.Builder(this).setTitle("Отключить Smart Life?").setPositiveButton("Удалить"){_,_->store.clear();home()}.setNegativeButton("Отмена",null).show()})
    }
    private fun login(){
        val saved=store.rememberedCode()
        if(saved!=null){qrLogin(saved);return}
        enterCode()
    }
    private fun enterCode(){
        val input=EditText(this).apply{hint="Код пользователя";isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT}
        val dialog=AlertDialog.Builder(this).setTitle("Smart Life: код пользователя").setMessage("На iPhone: Smart Life → Я → Настройки → Учетная запись и безопасность → Код пользователя. Введите его один раз. Код будет сохранен в зашифрованном виде для последующего QR-входа. QR-вход использует совместимый механизм Home Assistant; отдельной регистрации разработчика не требуется.").setView(input).setPositiveButton("Продолжить",null).setNegativeButton("Отмена",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val code=input.text.toString().trim();if(!code.matches(Regex("[A-Za-z0-9_-]{4,80}"))){input.error="Проверьте код";return@setOnClickListener};try{store.rememberCode(code)}catch(_:Exception){input.error="Не удалось безопасно сохранить код";return@setOnClickListener};dialog.dismiss();qrLogin(code)
        }};dialog.show()
    }
    private fun qrLogin(code:String){
        val id=++generation
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(14),dp(10),dp(14),dp(10))}
        val msg=text("Получаем QR-код…",16);val qr=ImageView(this)
        layout.addView(msg);layout.addView(qr,LinearLayout.LayoutParams(dp(220),dp(220)))
        val dialog=AlertDialog.Builder(this).setTitle("Вход в Smart Life").setView(layout).setNeutralButton("Другой код"){_,_->enterCode()}.setNegativeButton("Отмена",null).create()
        loginDialog=dialog;dialog.setOnDismissListener{generation++;loginDialog=null};dialog.show();dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        worker.execute{
            try{
                val client=TuyaClient(store);val token=client.qr(code)
                val matrix=QRCodeWriter().encode("tuyaSmart--qrLogin?token="+token,BarcodeFormat.QR_CODE,420,420)
                val pixels=IntArray(420*420){i->if(matrix[i%420,i/420])Color.BLACK else Color.WHITE}
                val bitmap=Bitmap.createBitmap(pixels,420,420,Bitmap.Config.ARGB_8888)
                runOnUiThread{if(valid(id)&&dialog.isShowing){qr.setImageBitmap(bitmap);msg.text="В Smart Life нажмите + → Сканировать. Подтвердите вход."}}
                val deadline=android.os.SystemClock.elapsedRealtime()+180000
                var auth:JSONObject?=null
                while(android.os.SystemClock.elapsedRealtime()<deadline&&!Thread.currentThread().isInterrupted){
                    if(generation!=id)break
                    Thread.sleep(3000)
                    try{auth=client.poll(code,token)}catch(e:TuyaClient.Failure){
                        if(!e.message.orEmpty().contains("не ответил вовремя"))throw e
                        runOnUiThread{if(valid(id)&&dialog.isShowing)msg.text="Сервер отвечает медленно. Подтвердите вход в Smart Life; повторяем проверку."}
                    }
                    if(auth!=null)break
                }
                val result=auth?:throw TuyaClient.Failure("Вход не подтвержден или код истек")
                runOnUiThread{if(valid(id)&&dialog.isShowing){dialog.dismiss();AlertDialog.Builder(this).setTitle("Сохранить подключение?").setMessage("Облачная сессия хранится на приставке в зашифрованном виде. Удалить ее можно в меню Smart Life.").setPositiveButton("Сохранить"){_,_->try{client.accept(result);refresh()}catch(e:Exception){home("Не удалось сохранить подключение")}}.setNegativeButton("Отмена",null).show()}}
            }catch(e:Exception){runOnUiThread{if(valid(id)&&dialog.isShowing){dialog.dismiss();home(error(e))}}}
        }
    }
    private fun refresh(){
        val id=++generation;frame("Smart Life","Загрузка устройств…");row(card("← Назад"){home()})
        worker.execute{try{TuyaClient(store).devices();runOnUiThread{if(valid(id))home()}}catch(e:Exception){runOnUiThread{if(valid(id))home(error(e))}}}
    }
    private val names=mapOf("switch" to "Питание","switch_1" to "Питание","switch_led" to "Подсветка","temp_set" to "Заданная температура","temp_current" to "Текущая температура","temp_set_f" to "Заданная температура, °F","temp_current_f" to "Температура, °F","mode" to "Режим","work_mode" to "Режим","bright_value" to "Яркость","bright_value_v2" to "Яркость","temp_value" to "Температура цвета","temp_value_v2" to "Температура цвета","colour_data" to "Цвет","colour_data_v2" to "Цвет","cur_power" to "Мощность","cur_current" to "Ток","cur_voltage" to "Напряжение","add_ele" to "Энергопотребление","child_lock" to "Блокировка от детей","work_state" to "Состояние","eco" to "Экономичный режим","upper_temp" to "Датчик upper_temp","lower_temp" to "Нижний предел","temp_floor" to "Температура пола","floor_temp" to "Температура пола","temp_current_external" to "Внешний датчик","temp_current_internal" to "Внутренний датчик","temp_correction" to "Поправка датчика")
    private val thermostatPrefs by lazy{getSharedPreferences("tuya_thermostat_display",MODE_PRIVATE)}
    private val enums=mapOf("auto" to "Авто","manual" to "Ручной","heat" to "Нагрев","cool" to "Охлаждение","eco" to "Экономичный","white" to "Белый","colour" to "Цветной","scene" to "Сценарий","music" to "Музыка","on" to "Вкл.","off" to "Выкл.")
    private fun values(j:JSONObject?):JSONObject{
        val x=j?.opt("values")
        return if(x is JSONObject)x else try{JSONObject(x?.toString()?:"{}")}catch(_:Exception){JSONObject()}
    }
    private fun index(a:JSONArray?):Map<String,JSONObject> = (0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}.associateBy{it.optString("code")}
    private fun display(code:String,v:Any?,meta:JSONObject?):String{
        if(v==null||v==JSONObject.NULL)return "Нет данных"
        if(v is Boolean)return if(v)"Вкл." else "Выкл."
        if(v is Number){val scale=values(meta).optInt("scale").coerceIn(0,6);val unit=values(meta).optString("unit");return (v.toDouble()/10.0.pow(scale)).toString().removeSuffix(".0")+(if(unit.isBlank())"" else " "+unit)}
        return enums[v.toString()]?:v.toString().take(100)
    }
    private fun open(device:String,note:String=""){
        current=device;val id=++generation;busy=true;frame("Smart Life",note.ifBlank{"Получаем состояние и функции…"});row(card("← Назад"){home()})
        worker.execute{
            try{
                val client=TuyaClient(store);val d=client.detail(device);val spec=try{client.spec(device)}catch(_:Exception){JSONObject()}
                runOnUiThread{if(valid(id)){busy=false;render(d,spec,note)}}
            }catch(e:Exception){runOnUiThread{if(valid(id)){busy=false;frame("Smart Life",error(e));row(card("← Назад"){home()},card("Повторить"){open(device)})}}}
        }
    }
    private fun render(d:JSONObject,spec:JSONObject,note:String){
        lastDevice=d;lastSpec=spec
        if(d.optString("category") in setOf("wk","wkf","qn")){renderThermostat(d,spec,note);return}
        val id=d.getString("id");val online=d.optBoolean("online",false)
        val snapshot=index(d.optJSONArray("status"))
        val power=listOf("switch_led","switch","switch_1").firstNotNullOfOrNull{snapshot[it]?.opt("value") as? Boolean}
        HomeDashboard(this).setSummary("t:"+id,if(!online)"Не в сети" else if(power==null)"В сети" else if(power)"Включено" else "Выключено")
        frame(d.optString("name","Устройство"),note.ifBlank{category(d.optString("category"))+" · Облако · "+if(online)"В сети" else "Не в сети"})
        val remote=d.optString("category") in setOf("wnykq","ykq","infrared")
        row(card("← Устройства"){backToDevices()},card("↻ Обновить"){open(id)},if(remote)card("Сценарии","ИК-команды"){scenes()} else card(if(advanced)"Основное" else "Настройки","Дополнительные параметры"){advanced=!advanced;render(d,spec,"")})
        val functions=index(spec.optJSONArray("functions"));val ranges=index(spec.optJSONArray("status"));val states=index(d.optJSONArray("status"))
        val keys=(functions.keys+states.keys).filter{it.isNotBlank()}.distinct()
        val primary=setOf("switch","switch_1","switch_led","bright_value","bright_value_v2","temp_value","temp_value_v2","colour_data","colour_data_v2","mode","work_mode","cur_power","cur_current","cur_voltage","add_ele")
        val selected=keys.filter{code-> val main=code in primary||code.matches(Regex("switch_[2-9]"));if(advanced)!main else main}
        val cards=selected.sortedBy{if(it.startsWith("switch"))0 else if(it.startsWith("bright"))1 else if(it.startsWith("colour"))2 else 3}.map{code->
            val f=functions[code];val meta=f?:ranges[code];val type=f?.optString("type").orEmpty().lowercase()
            val supported=code in setOf("switch","switch_1","switch_led","temp_set","temp_set_f","mode","work_mode","bright_value","bright_value_v2","temp_value","temp_value_v2","colour_data_v2")||code.matches(Regex("switch_[2-9]"))
            val editable=online&&f!=null&&supported&&(type in setOf("boolean","integer","enum")||code=="colour_data_v2"&&type=="json")
            val value=states[code]?.opt("value")
            card(names[code]?:code,display(code,value,meta)+(if(editable)" · Изменить" else "")){if(editable&&f!=null){if(type=="boolean"&&value is Boolean&&code.startsWith("switch"))send(id,code,!value) else edit(id,code,f,value)}else AlertDialog.Builder(this).setTitle(names[code]?:code).setMessage(display(code,value,meta)).setPositiveButton("Закрыть",null).show()}
        }
        rows(cards)
        if(remote)content.addView(text("Команды ИК-пульта доступны через сценарии Smart Life.",16)) else if(cards.isEmpty())content.addView(text(if(advanced)"Нет дополнительных параметров" else "Основные параметры не переданы. Откройте настройки.",16))
    }
    // Known BHT-002 behavior: product IAYz2WK1th0cMLmL uses raw half-degrees
    // for both temp_set and upper_temp, despite incorrect cloud scale metadata.
    // Reference: home-assistant/core#191140, tuya-device-handlers#738.
    private fun renderThermostat(d:JSONObject,spec:JSONObject,note:String){
        val id=d.getString("id")
        val online=d.optBoolean("online",false)
        val functions=index(spec.optJSONArray("functions"))
        val ranges=index(spec.optJSONArray("status"))
        val states=index(d.optJSONArray("status"))
        fun raw(code:String)=states[code]?.opt("value")
        fun number(code:String)=raw(code)?.toString()?.toDoubleOrNull()?.takeIf{it.isFinite()}
        val product=d.optString("product_id")
        val targetMeta=values(functions["temp_set"]?:ranges["temp_set"])
        val upperMeta=values(ranges["upper_temp"]?:functions["upper_temp"])
        val known=product.equals("IAYz2WK1th0cMLmL",ignoreCase=true)
        val similar=d.optString("category")=="wk"&&number("temp_set")!=null&&number("upper_temp")!=null&&
            !states.containsKey("temp_current")&&!states.containsKey("temp_current_f")&&
            targetMeta.optInt("scale",-1)==1&&targetMeta.optInt("min",-1)==10&&targetMeta.optInt("max",-1)==70&&
            upperMeta.optInt("scale",-1)==0
        val confirmed=similar&&thermostatPrefs.getBoolean("half:"+id+":"+product,false)
        val half=known||confirmed
        val pending=similar&&!half
        val targetCode=if(states.containsKey("temp_set")||functions.containsKey("temp_set"))"temp_set" else "temp_set_f"
        val currentCode=if(half)"upper_temp" else listOf("temp_current","temp_current_f","temp_current_internal","current_temperature").firstOrNull{number(it)!=null}
        val f=functions[targetCode]
        val m=values(f?:ranges[targetCode])
        fun degrees(code:String?,halfUnits:Boolean=false):Double?{
            if(code==null)return null
            val n=number(code)?:return null
            if(halfUnits)return n/2.0
            val meta=values(ranges[code]?:functions[code])
            if(!meta.has("scale"))return null
            return n/10.0.pow(meta.optInt("scale").coerceIn(0,6))
        }
        fun fmt(n:Double?,unit:String="°C"):String{
            if(n==null)return "—"
            return java.text.DecimalFormat("0.##",java.text.DecimalFormatSymbols(java.util.Locale("ru"))).format(n)+" "+unit
        }
        val target=if(pending)null else degrees(targetCode,half)
        val room=degrees(currentCode,half)
        val unit=if(targetCode.endsWith("_f"))"°F" else "°C"
        val roomUnit=if(currentCode?.endsWith("_f")==true)"°F" else "°C"
        HomeDashboard(this).setSummary("t:"+id,if(!online)"Не в сети" else listOfNotNull(room?.let{fmt(it,roomUnit)},target?.let{"Цель "+fmt(it,unit)}).joinToString(" · ").ifBlank{"В сети"})
        val title=d.optString("name").let{if(it.isBlank()||it.equals("thermostat",true))"Термостат" else it}
        frame(title,note.ifBlank{"Smart Life · "+if(online)"В сети" else "Не в сети"})
        row(card("← Устройства"){backToDevices()},card("↻ Обновить"){open(id)},card("Питание",if(raw("switch")==true)"Включено" else if(raw("switch")==false)"Выключено" else "Нет данных",online&&functions["switch"]?.optString("type")?.equals("Boolean",true)==true&&raw("switch") is Boolean){send(id,"switch",raw("switch")!=true)})
        fun metric(label:String,value:String,sub:String):View{
            return LinearLayout(this).apply{
                orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(10),dp(10),dp(10),dp(10))
                background=this@TuyaActivity.background(false)
                addView(text(label,16).apply{gravity=Gravity.CENTER;setTextColor(c("#B3C9D7"))})
                addView(text(value,46).apply{gravity=Gravity.CENTER;setTypeface(null,android.graphics.Typeface.BOLD)})
                addView(text(sub,12).apply{gravity=Gravity.CENTER;setTextColor(c("#B3C9D7"))})
            }
        }
        val metrics=LinearLayout(this)
        for(v in listOf(metric("Температура помещения",fmt(room,roomUnit),if(room==null)"Датчик не подтвержден" else if(online)"Показание датчика" else "Последнее показание"),
            metric("Заданная температура",fmt(target,unit),if(pending)"Требуется сверка шкалы" else if(online)"Уставка термостата" else "Последняя уставка"))){
            metrics.addView(v,LinearLayout.LayoutParams(0,dp(138),1f).apply{setMargins(dp(4),dp(6),dp(4),dp(6))})
        }
        content.addView(metrics)
        val scale=if(half)2.0 else 10.0.pow(m.optInt("scale").coerceIn(0,6))
        val min=if(half)maxOf(10L,m.optLong("min",10)) else m.optLong("min",0)
        val max=if(half)minOf(70L,m.optLong("max",70)) else m.optLong("max",0)
        val step=if(half)1L else m.optLong("step",1).coerceAtLeast(1)
        val rv=number(targetCode)?.takeIf{it==round(it)}?.toLong()
        val canSet=online&&!pending&&f?.optString("type")?.equals("Integer",true)==true&&
            rv!=null&&m.has("min")&&m.has("max")&&(half||m.has("scale"))&&min<max&&rv in min..max
        fun adjust(delta:Long){
            val old=rv?:return
            val next=old+delta
            if(!canSet||next !in min..max||(next-min)%step!=0L)return
            send(id,targetCode,next)
        }
        row(card("−",if(canSet)fmt(step/scale,unit) else "Недоступно",canSet&&rv!=null&&rv-step>=min){adjust(-step)},
            card("Установить температуру",if(canSet)fmt(min/scale,unit)+" – "+fmt(max/scale,unit) else "Проверьте шкалу / связь",canSet){
                val input=EditText(this).apply{inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED;setText((rv!!/scale).toString())}
                val dialog=AlertDialog.Builder(this).setTitle("Заданная температура").setMessage("Диапазон: "+fmt(min/scale,unit)+" – "+fmt(max/scale,unit)).setView(input).setPositiveButton("Применить",null).setNegativeButton("Отмена",null).create()
                dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                    val value=input.text.toString().replace(',','.').toDoubleOrNull()
                    val n=value?.times(scale)
                    if(n==null||!n.isFinite()||n<min||n>max||kotlin.math.abs(n-round(n))>0.00001||(round(n).toLong()-min)%step!=0L){input.error="Проверьте диапазон и шаг";return@setOnClickListener}
                    dialog.dismiss();send(id,targetCode,round(n).toLong())
                }};dialog.show()
            },
            card("+",if(canSet)fmt(step/scale,unit) else "Недоступно",canSet&&rv!=null&&rv+step<=max){adjust(step)})
        if(pending){
            row(card("Сверить шкалу BHT-002","Сравните с показаниями Smart Life"){AlertDialog.Builder(this).setTitle("Подтвердите показания")
                .setMessage("Возможная температура помещения: "+fmt(number("upper_temp")?.div(2))+"\nВозможная уставка: "+fmt(number("temp_set")?.div(2))+"\n\nПодтвердите только если оба значения совпадают с термостатом или Smart Life. До подтверждения изменение температуры отключено.")
                .setPositiveButton("Оба совпадают"){_,_->thermostatPrefs.edit().putBoolean("half:"+id+":"+product,true).apply();renderThermostat(d,spec,"Шкала подтверждена")}.setNegativeButton("Не совпадают",null).show()})
        }
        val settings=listOf("eco","child_lock","mode","work_mode","work_state").filter{states.containsKey(it)||functions.containsKey(it)}
        if(settings.isNotEmpty()){
            rows(settings.map{code->
                val fn=functions[code];val value=raw(code)
                val editable=online&&fn?.optString("type")?.lowercase() in setOf("boolean","enum")
                card(names[code]?:code,display(code,value,fn?:ranges[code]),editable){if(fn!=null)edit(id,code,fn,value)}
            })
        }
        row(card("Настройки термостата","Диагностика и сверка шкалы"){AlertDialog.Builder(this).setTitle("Настройки термостата").setItems(arrayOf("Диагностика","Сбросить сверку")){_,n->if(n==0){AlertDialog.Builder(this).setTitle("Диагностика термостата").setMessage(
            "Product ID: "+product.ifBlank{"не передан"}+"\nШкала: "+(if(half)"0,5 °C на единицу" else if(pending)"требуется подтверждение" else "по спецификации")+"\n"+
            listOf("temp_set","temp_current","upper_temp","temp_set_f","temp_current_f","temp_current_internal").filter{states.containsKey(it)}.joinToString("\n"){code->code+": "+raw(code)+"; scale="+values(ranges[code]?:functions[code]).optString("scale","—")}
        ).setPositiveButton("Закрыть",null).show()}else if(confirmed){thermostatPrefs.edit().remove("half:"+id+":"+product).apply();renderThermostat(d,spec,"Сверка сброшена")}else Toast.makeText(this,"Нет сохраненной сверки",Toast.LENGTH_SHORT).show()}.setNegativeButton("Закрыть",null).show()})
    }
    private fun edit(id:String,code:String,f:JSONObject,v:Any?){
        val title=names[code]?:code;val meta=values(f)
        when(f.optString("type").lowercase()){
            "boolean"->AlertDialog.Builder(this).setTitle(title).setItems(arrayOf("Включить","Выключить")){_,n->send(id,code,n==0)}.setNegativeButton("Отмена",null).show()
            "enum"->{val range=meta.optJSONArray("range")?:return;val a=(0 until range.length()).map{range.optString(it)};if(a.isEmpty())return;AlertDialog.Builder(this).setTitle(title).setItems(a.map{enums[it]?:it}.toTypedArray()){_,n->send(id,code,a[n])}.setNegativeButton("Отмена",null).show()}
            "integer"->{
                if(!meta.has("min")||!meta.has("max"))return
                val min=meta.getLong("min");val max=meta.getLong("max");val step=meta.optLong("step",1).coerceAtLeast(1);val scale=10.0.pow(meta.optInt("scale").coerceIn(0,6))
                val input=EditText(this).apply{inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED;setText(((v as? Number)?.toDouble()?.div(scale)?:min/scale).toString())}
                val dialog=AlertDialog.Builder(this).setTitle(title).setMessage("Допустимо: "+min/scale+" – "+max/scale+" "+meta.optString("unit")).setView(input).setPositiveButton("Применить",null).setNegativeButton("Отмена",null).create()
                dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{val n=input.text.toString().replace(',','.').toDoubleOrNull();val raw=n?.times(scale);if(raw==null||!raw.isFinite()||raw<min||raw>max||kotlin.math.abs(raw-round(raw))>0.00001||(round(raw).toLong()-min)%step!=0L){input.error="Проверьте значение и шаг";return@setOnClickListener};dialog.dismiss();send(id,code,round(raw).toLong())}};dialog.show()
            }
            "json"->if(code=="colour_data_v2"){
                val colors=arrayOf("Красный","Зеленый","Синий","Желтый","Фиолетовый","Голубой")
                val hue=intArrayOf(0,120,240,60,280,180)
                val h=meta.optJSONObject("h");val s=meta.optJSONObject("s");val b=meta.optJSONObject("v")
                if(h==null||s==null||b==null){AlertDialog.Builder(this).setMessage("Формат цветовой команды не подтвержден спецификацией").setPositiveButton("Закрыть",null).show();return}
                AlertDialog.Builder(this).setTitle(title).setItems(colors){_,n->val angle=hue[n];if(angle in h.optInt("min",0)..h.optInt("max",360))send(id,code,JSONObject().put("h",angle).put("s",s.optInt("max",1000)).put("v",b.optInt("max",1000)).toString())}.setNegativeButton("Отмена",null).show()
            }
        }
    }
    private fun send(id:String,code:String,value:Any){
        if(busy)return;busy=true;val gen=++generation;status.text="Отправляем команду…"
        worker.execute{try{TuyaClient(store).send(id,code,value);runOnUiThread{if(valid(gen))open(id,"Команда принята · проверяем состояние")}}catch(e:Exception){runOnUiThread{if(valid(gen))open(id,"Команда не подтверждена · "+error(e))}}}
    }
    private fun scenes(){
        current=null;val id=++generation;frame("Сценарии Smart Life","Загрузка…");row(card("← Назад"){home()})
        worker.execute{try{val a=TuyaClient(store).scenes();runOnUiThread{if(valid(id)){
            frame("Сценарии Smart Life","Для ИК-пульта создайте сценарии «Запуск одним нажатием» на iPhone.")
            row(card("← Назад"){home()},card("↻ Обновить"){scenes()})
            rows((0 until a.length()).mapNotNull{a.optJSONObject(it)}.filter{it.optString("scene_id").isNotBlank()}.map{j->card(j.optString("name"),"Запустить"){AlertDialog.Builder(this).setTitle(j.optString("name")).setMessage("Выполнить сценарий?").setPositiveButton("Выполнить"){_,_->val gen=++generation;status.text="Отправляем…";worker.execute{try{TuyaClient(store).trigger(j.getString("homeId"),j.getString("scene_id"));runOnUiThread{if(valid(gen)){status.text="Сценарий принят";scenes()}}}catch(e:Exception){runOnUiThread{if(valid(gen))status.text=error(e)}}}}.setNegativeButton("Отмена",null).show()}})
        }}}catch(e:Exception){runOnUiThread{if(valid(id))status.text=error(e)}}}
    }
    private fun backToDevices(){if(intent.getBooleanExtra("from_home",false))finish() else home()}
    override fun onBackPressed(){if(current!=null&&advanced){advanced=false;val d=lastDevice;val s=lastSpec;if(d!=null&&s!=null)render(d,s,"") else backToDevices()}else if(current!=null)backToDevices() else super.onBackPressed()}
    override fun onDestroy(){generation++;loginDialog?.dismiss();worker.shutdownNow();super.onDestroy()}
}
