package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.InputType
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.round

class SmartHomeActivity:Activity(){
    private val store by lazy{SmartHomeStore(this)}
    private val worker=Executors.newSingleThreadExecutor()
    private var devices:List<XiaomiQrLogin.Device> = emptyList()
    private var session:XiaomiQrLogin?=null
    private var qrDialog:AlertDialog?=null
    private var generation=0
    private var regionFilter:Set<String>?=null
    private val regionPrefs by lazy{getSharedPreferences("smart_home_display",MODE_PRIVATE)}
    private var current:XiaomiQrLogin.Device?=null
    private var definition:SmartSpec.Definition?=null
    private var values=mapOf<Pair<Int,Int>,Any>()
    private var transport=""
    private var automaticTransport=true
    private var busy=false
    private lateinit var root:LinearLayout
    private lateinit var header:TextView
    private lateinit var status:TextView
    private lateinit var content:LinearLayout
    private val regions=mapOf("ru" to "Россия","cn" to "Китай","de" to "Европа","sg" to "Сингапур","us" to "США","tw" to "Тайвань","in" to "Индия","i2" to "Индия (2)")
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun c(s:String)=Color.parseColor(s)
    private fun txt(s:String,size:Int,color:Int=Color.WHITE)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);gravity=Gravity.CENTER_VERTICAL}
    private fun bg(f:Boolean)=GradientDrawable().apply{cornerRadius=dp(12).toFloat();setColor(if(f)c("#D4E7F5") else c("#294658"));if(f)setStroke(dp(2),Color.WHITE)}
    private fun card(title:String,sub:String="",enabled:Boolean=true,click:()->Unit):View{
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(13),dp(8),dp(13),dp(8));id=View.generateViewId();isFocusable=enabled;isClickable=enabled;isEnabled=enabled;background=bg(false);alpha=if(enabled)1f else .45f}
        val label=txt(title,17).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
        box.addView(label)
        val detail=txt(sub,12,c("#BCCDD9")).apply{maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END}
        if(sub.isNotBlank())box.addView(detail)
        box.setOnFocusChangeListener{_,f->box.background=bg(f);label.setTextColor(if(f)c("#142530") else Color.WHITE);detail.setTextColor(if(f)c("#385165") else c("#BCCDD9"))}
        if(enabled)box.setOnClickListener{click()}
        return box
    }
    private fun row(vararg cards:View){
        val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        for(v in cards)line.addView(v,LinearLayout.LayoutParams(0,dp(82),1f).apply{setMargins(dp(4),dp(4),dp(4),dp(4))})
        content.addView(line)
    }
    private fun rows(cards:List<View>){
        for(chunk in cards.chunked(3)){
            val padded=chunk.toMutableList()
            while(padded.size<3)padded.add(View(this))
            row(*padded.toTypedArray())
        }
    }
    private fun caption(s:String){content.addView(txt(s,15,c("#D4E7F5")),LinearLayout.LayoutParams(-1,dp(36)))}
    private fun frame(title:String,message:String){
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(30),dp(20),dp(30),dp(16));setBackgroundColor(c("#142530"))}
        header=txt(title,28).apply{typeface=Typeface.DEFAULT_BOLD}
        root.addView(header,LinearLayout.LayoutParams(-1,dp(44)))
        status=txt(message,14,c("#B3C9D7")).apply{maxLines=3}
        root.addView(status,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        val sc=ScrollView(this).apply{isFillViewport=true;isFocusable=false;isVerticalScrollBarEnabled=false}
        content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;descendantFocusability=android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS}
        sc.addView(content);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        devices=store.load()
        regionFilter=regionPrefs.getStringSet("regions",null)?.toSet()
        showHome()
        if(intent.getBooleanExtra("configure",false))connect()
    }
    private fun showHome(message:String=""){
        generation++;busy=false;current=null;definition=null;values=emptyMap();transport=""
        val list=devices.filter{regionFilter==null||it.region in regionFilter.orEmpty()}
        frame("Умный дом",message.ifBlank{if(devices.isEmpty())"Подключите Xiaomi Home для импорта устройств" else "Устройств: "+list.size+" · "+(regionLabel())})
        row(card("＋ Xiaomi Home","Вход по QR · импорт устройств"){connect()},
            card("Регионы",regionLabel()){chooseRegion()},
            card("← Назад","Главный экран"){finish()})
        row(card("Smart Life / Tuya","Подключение и устройства"){startActivity(Intent(this,TuyaActivity::class.java))})
        val tuya=TuyaStore(this).devices()
        if(tuya.length()>0){
            caption("Устройства Smart Life")
            rows((0 until tuya.length()).mapNotNull{tuya.optJSONObject(it)}.map{d->card(d.optString("name","Устройство"),"Smart Life · "+TuyaActivity.category(d.optString("category"))){startActivity(Intent(this,TuyaActivity::class.java).putExtra("device",d.optString("id")))}})
        }
        if(list.isNotEmpty()){
            caption("Устройства Xiaomi Home")
            rows(list.sortedWith(compareBy<XiaomiQrLogin.Device>{if(it.region=="ru")0 else if(it.region=="cn")1 else 2}.thenBy{it.name.lowercase()}).map{d->
                val kind=when{d.model.contains(".vacuum.")->"Робот-пылесос";d.model.contains(".airpurifier.")->"Воздухоочиститель";else->d.model.ifBlank{"Устройство"}}
                card(d.name,kind+" · "+(regions[d.region]?:d.region)+" · Авто"){open(d)}
            })
        }
        caption("Ранее подключенный пылесос")
        row(card("Deerma X70","Старое подключение и ручной токен"){startActivity(Intent(this,VacuumActivity::class.java))},
            card("Диагностика","Последний импорт"){AlertDialog.Builder(this).setTitle("Диагностика").setMessage(lastReport.ifBlank{"Выполните импорт устройств"}).setPositiveButton("Закрыть",null).show()},
            card("Отключить аккаунт","Удалить импорт и сессию",devices.isNotEmpty()){AlertDialog.Builder(this).setTitle("Удалить подключение?").setMessage("Будут удалены импортированные устройства и облачная сессия. Старое отдельное подключение Deerma X70 не изменится.").setPositiveButton("Удалить"){_,_->store.clear();devices=emptyList();showHome()}.setNegativeButton("Отмена",null).show()})
    }
    override fun onResume(){super.onResume();if(::root.isInitialized&&current==null&&session==null)showHome()}
    private var lastReport=""
    private fun regionLabel():String=regionFilter?.let{set->if(set.isEmpty())"Не выбрано" else set.map{regions[it]?:it}.joinToString(", ")}?:"Все регионы"
    private fun chooseRegion(){
        val keys=devices.map{it.region}.distinct().sortedWith(compareBy<String>{if(it=="ru")0 else if(it=="cn")1 else 2}.thenBy{it})
        if(keys.isEmpty()){AlertDialog.Builder(this).setMessage("Сначала импортируйте устройства").setPositiveButton("Закрыть",null).show();return}
        val selected=BooleanArray(keys.size){regionFilter==null||keys[it] in regionFilter.orEmpty()}
        AlertDialog.Builder(this).setTitle("Показывать регионы")
            .setMultiChoiceItems(keys.map{regions[it]?:it}.toTypedArray(),selected){_,n,checked->selected[n]=checked}
            .setPositiveButton("Применить"){_,_->
                regionFilter=keys.filterIndexed{n,_->selected[n]}.toSet().takeUnless{it.size==keys.size}
                if(regionFilter==null)regionPrefs.edit().remove("regions").apply() else regionPrefs.edit().putStringSet("regions",regionFilter.orEmpty()).apply()
                showHome()
            }.setNeutralButton("Все"){_,_->regionFilter=null;regionPrefs.edit().remove("regions").apply();showHome()}.setNegativeButton("Отмена",null).show()
    }
    private fun connect(){
        if(session!=null)return
        AlertDialog.Builder(this).setTitle("Подключить Xiaomi Home")
            .setMessage("После входа по QR AirTV запросит список устройств во всех регионах аккаунта. Для управления через облако сессия Xiaomi и локальные токены будут сохранены в зашифрованном виде на приставке только после вашего подтверждения.")
            .setPositiveButton("Продолжить"){_,_->startLogin()}.setNegativeButton("Отмена",null).show()
    }
    private fun startLogin(){
        val login=XiaomiQrLogin();session=login
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(16),dp(8),dp(16),dp(8))}
        val msg=txt("Получаем QR-код…",16).apply{gravity=Gravity.CENTER}
        val qr=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="QR-код Xiaomi"}
        layout.addView(msg,LinearLayout.LayoutParams(-1,-2));layout.addView(qr,LinearLayout.LayoutParams(dp(220),dp(220)))
        val dialog=AlertDialog.Builder(this).setTitle("Xiaomi Home").setView(layout).setNegativeButton("Отмена",null).create()
        qrDialog=dialog
        dialog.setOnDismissListener{login.cancel();if(session===login){session=null;qrDialog=null}}
        dialog.show();dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        worker.execute{
            try{
                val found=login.fetch({bitmap->runOnUiThread{
                    if(session===login&&dialog.isShowing){qr.setImageBitmap(bitmap);msg.text="Отсканируйте камерой телефона и подтвердите вход на сайте Xiaomi."}
                }},{stage->runOnUiThread{if(session===login&&dialog.isShowing){qr.visibility=View.GONE;msg.text=stage}}},true)
                runOnUiThread{
                    if(session!==login||!dialog.isShowing||isFinishing||isDestroyed)return@runOnUiThread
                    lastReport=login.diagnostics;dialog.dismiss()
                    if(found.isEmpty())AlertDialog.Builder(this).setTitle("Устройства не найдены").setMessage(lastReport).setPositiveButton("Закрыть",null).show()
                    else AlertDialog.Builder(this).setTitle("Найдено устройств: "+found.size)
                        .setMessage(found.groupingBy{it.region}.eachCount().entries.joinToString("\n"){(regions[it.key]?:it.key)+": "+it.value}+"\n\nСохранить зашифрованное подключение? При новом импорте прежний список будет заменен.")
                        .setPositiveButton("Сохранить"){_,_->
                            try{store.save(found);devices=found;regionFilter=null;regionPrefs.edit().remove("regions").apply();showHome("Импорт завершен · "+found.size+" устройств")}
                            catch(_:Exception){showHome("Не удалось безопасно сохранить подключение")}
                        }.setNegativeButton("Отмена",null).show()
                }
            }catch(e:Exception){runOnUiThread{
                if(session!==login||!dialog.isShowing||isFinishing||isDestroyed)return@runOnUiThread
                dialog.dismiss()
                AlertDialog.Builder(this).setTitle("Вход не выполнен").setMessage(if(e is XiaomiQrLogin.LoginError)e.message else "Ошибка соединения: "+e.javaClass.simpleName).setPositiveButton("Закрыть",null).show()
            }}
        }
    }
    private fun open(d:XiaomiQrLogin.Device){
        generation++;current=d;definition=null;values=emptyMap();transport=""
        load(d,true)
    }
    private fun alive(id:Int,d:XiaomiQrLogin.Device)=id==generation&&current===d&&!isFinishing&&!isDestroyed
    private fun local(d:XiaomiQrLogin.Device):VacuumClient?{
        val parts=d.ip.split(".").mapNotNull{it.toIntOrNull()}
        if(parts.size!=4||parts.any{it !in 0..255}||!d.token.matches(Regex("[0-9a-fA-F]{32}")))return null
        if(!(parts[0]==10||parts[0]==192&&parts[1]==168||parts[0]==172&&parts[1] in 16..31))return null
        return VacuumClient(d.ip,d.token,d.session.did.toLongOrNull()?.takeIf{it in 0L..0xffffffffL})
    }
    private fun readValues(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition,mode:String):Map<Pair<Int,Int>,Any>{
        val props=spec.properties.filter{it.readable}
        if(props.isEmpty())error("Нет читаемых свойств для проверки связи")
        val out=mutableMapOf<Pair<Int,Int>,Any>()
        val client=if(mode=="LAN")local(d)?:error("Нет локальных параметров") else null
        val cloud=if(mode=="Cloud")XiaomiQrLogin() else null
        for(batch in props.chunked(8)){
            val arr=JSONArray()
            for(p in batch)arr.put(JSONObject().put("did",if(mode=="LAN")"${p.siid}-${p.piid}" else d.session.did).put("siid",p.siid).put("piid",p.piid))
            val response=if(client!=null)client.genericGet(arr) else requireNotNull(cloud).genericGet(d.session,arr)
            for(i in 0 until response.length()){
                val item=response.optJSONObject(i)?:continue
                if(item.optInt("code",-1)!=0)continue
                val value=item.opt("value")?:continue
                if(value is Number||value is Boolean)out[item.optInt("siid") to item.optInt("piid")]=value
            }
        }
        check(out.isNotEmpty()){"Устройство не вернуло доступных свойств"}
        return out
    }
    private fun load(d:XiaomiQrLogin.Device,preferLocal:Boolean){
        val id=++generation;busy=true;automaticTransport=preferLocal
        render(d,"Загружаем спецификацию и состояние…")
        worker.execute{
            var spec:SmartSpec.Definition?=null
            try{
                spec=SmartSpec.load(d)
                val result:Map<Pair<Int,Int>,Any>
                var mode="Cloud"
                var localResult:Map<Pair<Int,Int>,Any>?=null
                if(preferLocal&&local(d)!=null){
                    try{localResult=readValues(d,spec,"LAN");mode="LAN"}catch(_:Exception){}
                }
                result=localResult?:readValues(d,spec,"Cloud")
                runOnUiThread{if(alive(id,d)){definition=spec;values=result;transport=mode;busy=false;render(d,if(mode=="LAN")"Локальная сеть · "+d.ip else "Облако Xiaomi · "+(regions[d.region]?:d.region))}}
            }catch(e:Exception){
                val detail=if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else if(e is VacuumClient.ExchangeError)e.message.orEmpty() else e.message?.takeIf{it in listOf("Для модели нет публичной MIoT-спецификации","Спецификация не соответствует устройству","Устройство не вернуло доступных свойств")}?:e.javaClass.simpleName
                runOnUiThread{if(alive(id,d)){definition=spec;values=emptyMap();transport="";busy=false;render(d,"Не удалось получить состояние · "+detail)}}
            }
        }
    }
    private fun format(p:SmartSpec.Property,v:Any?):String{
        if(v==null)return "Нет данных"
        if(v is Boolean)return if(v)"Вкл." else "Выкл."
        val choice=p.choices.firstOrNull{it.value==v||(it.value is Number&&v is Number&&it.value.toDouble()==v.toDouble())}
        val unit=when(p.unit){"percentage"->"%";"celsius"->"°C";"microgram-per-cubic-meter"->"мкг/м³";"hours"->"ч";"minutes"->"мин";"seconds"->"с";"square-meter"->"м²";"meter"->"м";"pascal"->"Па";else->p.unit}
        return choice?.title?:v.toString()+(if(unit.isBlank())"" else " "+unit)
    }
    private fun render(d:XiaomiQrLogin.Device,message:String){
        frame(d.name,(regions[d.region]?:d.region)+" · "+d.model+"\n"+message)
        row(card("← Устройства","К списку"){showHome()},
            card("↻ Обновить","Авто: Wi-Fi, затем облако",!busy){load(d,true)},
            card("Облако Xiaomi","Проверить облачное управление",!busy){load(d,false)})
        val spec=definition?:return
        if(d.model.contains(".vacuum.")){
            row(card("История уборок","Записи Xiaomi Home",!busy){vacuumDetails(d,spec,true)},
                card("Карта и маршрут","Последние данные робота",!busy){vacuumDetails(d,spec,false)},
                card("Модель устройства",d.model){AlertDialog.Builder(this).setTitle("Модель пылесоса").setMessage(d.model+" · "+(regions[d.region]?:d.region)).setPositiveButton("Закрыть",null).show()})
        }
        if(spec.properties.isEmpty()&&spec.actions.isEmpty()){caption("Нет доступных стандартных функций для этой модели");return}
        if(spec.actions.isNotEmpty()){
            caption("Команды")
            rows(spec.actions.map{a->card(a.title,spec.serviceTitles[a.service]?:a.service,!busy&&transport.isNotBlank()){confirm(a.title){send(d,a,null,null)}}})
        }
        val ordered=spec.properties.sortedWith(compareByDescending<SmartSpec.Property>{it.writable}.thenBy{it.siid}.thenBy{it.piid})
        for((service,props) in ordered.groupBy{it.service}){
            caption(spec.serviceTitles[service]?:when(service){"air-purifier"->"Очиститель воздуха";"environment"->"Воздух";"battery"->"Аккумулятор";"vacuum","robot-cleaner"->"Уборка";"filter","filter-2"->"Фильтр";else->service})
            rows(props.map{p->
                val value=values[p.siid to p.piid]
                val canWrite=p.writable&&!busy&&transport.isNotBlank()
                card(p.title,format(p,value)+(if(canWrite)" · Изменить" else ""),canWrite){edit(d,p,value)}
            })
        }
    }
    private fun vacuumDetails(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition,history:Boolean){
        if(busy)return
        val id=++generation
        busy=true
        frame(d.name,if(history)"Получаем историю из облака Xiaomi…" else "Получаем данные карты и маршрута…")
        row(card("← Назад","Управление"){generation++;busy=false;render(d,"Управление устройством")})
        worker.execute{
            try{
                val result=if(history)VacuumRecords.history(d,spec,local(d),automaticTransport) else VacuumRecords.map(d,spec,local(d),automaticTransport)
                runOnUiThread{
                    if(!alive(id,d))return@runOnUiThread
                    busy=false
                    frame(d.name,result.note)
                    row(card("← Назад","Управление"){generation++;render(d,"Управление устройством")},
                        card("↻ Обновить",if(history)"История уборок" else "Карта и маршрут"){vacuumDetails(d,spec,history)},
                        card("Модель",d.model){AlertDialog.Builder(this).setTitle("Модель").setMessage(d.model).setPositiveButton("Закрыть",null).show()})
                    result.floor?.let{bitmap->
                        caption("План помещения · белый круг — робот, зеленый квадрат — база (если переданы)")
                        content.addView(ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setImageBitmap(bitmap)},LinearLayout.LayoutParams(-1,dp(360)))
                    }
                    if(result.points.isNotEmpty()){
                        caption("Маршрут по полученным координатам; последняя точка — последнее известное положение")
                        content.addView(VacuumRecords.RouteView(this,result.points),LinearLayout.LayoutParams(-1,dp(300)))
                    }
                    for(record in result.records){
                        caption(record.title)
                        content.addView(txt(record.detail,16,c("#D4E7F5")),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
                    }
                }
            }catch(e:Exception){runOnUiThread{if(alive(id,d)){busy=false;render(d,"Не удалось получить данные · "+(if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else e.javaClass.simpleName))}}}
        }
    }
    private fun confirm(title:String,action:()->Unit){
        AlertDialog.Builder(this).setTitle(title).setMessage("Отправить команду выбранному устройству?").setPositiveButton("Выполнить"){_,_->action()}.setNegativeButton("Отмена",null).show()
    }
    private fun edit(d:XiaomiQrLogin.Device,p:SmartSpec.Property,value:Any?){
        if(p.format=="bool"){
            AlertDialog.Builder(this).setTitle(p.title).setItems(arrayOf("Включить","Выключить")){_,n->send(d,null,p,n==0)}.setNegativeButton("Отмена",null).show();return
        }
        if(p.choices.isNotEmpty()){
            AlertDialog.Builder(this).setTitle(p.title).setItems(p.choices.map{it.title}.toTypedArray()){_,n->send(d,null,p,p.choices[n].value)}.setNegativeButton("Отмена",null).show();return
        }
        if(p.range.size!=3)return
        val (min,max,step)=p.range
        val input=EditText(this).apply{inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED;isSingleLine=true;setText((value as? Number)?.toString()?:min.toString())}
        val dialog=AlertDialog.Builder(this).setTitle(p.title).setMessage("Диапазон: "+min+" – "+max+"; шаг "+step).setView(input).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=input.text.toString().replace(',','.').toDoubleOrNull()
            if(n==null||!n.isFinite()||n<min||n>max||kotlin.math.abs((n-min)/step-round((n-min)/step))>0.00001){input.error="Проверьте диапазон и шаг";return@setOnClickListener}
            dialog.dismiss();send(d,null,p,if(p.format in listOf("float","double"))n else n.toLong())
        }}
        dialog.show()
    }
    private fun send(d:XiaomiQrLogin.Device,a:SmartSpec.Action?,p:SmartSpec.Property?,value:Any?){
        if(busy||transport.isBlank()||current!==d)return
        val spec=definition?:return
        val auto=automaticTransport;val id=++generation;busy=true
        render(d,"Отправляем команду…")
        worker.execute{
            var acknowledged=false
            try{
                // Only switch transports before sending a write. Never repeat an unconfirmed action.
                var mode="Cloud"
                if(auto&&local(d)!=null){
                    try{readValues(d,spec,"LAN");mode="LAN"}catch(_:Exception){}
                }
                if(mode=="Cloud")readValues(d,spec,"Cloud")
                if(mode=="LAN"){
                    val client=local(d)?:error("Нет локальных параметров")
                    if(a!=null)client.action(a.siid,a.aiid) else if(p!=null&&value!=null)client.genericSet(p.siid,p.piid,value)
                }else{
                    val cloud=XiaomiQrLogin()
                    if(a!=null)cloud.cloudAction(d.session,a.siid,a.aiid) else if(p!=null&&value!=null)cloud.genericSet(d.session,p.siid,p.piid,value)
                }
                acknowledged=true
                val fresh=readValues(d,spec,mode)
                runOnUiThread{if(alive(id,d)){values=fresh;transport=mode;busy=false;render(d,"Команда подтверждена · "+(if(mode=="LAN")"Wi-Fi" else "облако Xiaomi"))}}
            }catch(e:Exception){
                val detail=if(e is XiaomiQrLogin.LoginError||e is VacuumClient.ExchangeError)e.message.orEmpty() else e.javaClass.simpleName
                runOnUiThread{if(alive(id,d)){busy=false;transport="";values=emptyMap();render(d,(if(acknowledged)"Команда принята, статус не получен" else "Команда не подтверждена")+" · "+detail)}}
            }
        }
    }
    override fun onBackPressed(){if(current!=null)showHome() else super.onBackPressed()}
    override fun onDestroy(){generation++;session?.cancel();qrDialog?.dismiss();worker.shutdownNow();super.onDestroy()}
}
