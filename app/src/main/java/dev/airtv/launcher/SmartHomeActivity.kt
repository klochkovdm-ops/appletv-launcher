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
    private var page="main"
    private var homeFilter="all"
    private var accountPage=false
    private data class HomeTile(val key:String,val title:String,val sub:String,val group:String,val open:()->Unit)
    private val dashboard by lazy{HomeDashboard(this)}
    private var favoriteOnly=false
    private var roomFilter:String?=null
    private val groups=linkedMapOf("clean" to "Уборка","climate" to "Климат","light" to "Освещение","power" to "Питание","remote" to "Пульты и сценарии","other" to "Другие устройства")
    private lateinit var root:LinearLayout
    private lateinit var header:TextView
    private lateinit var status:TextView
    private lateinit var content:LinearLayout
    private val regions=mapOf("ru" to "Россия","cn" to "Китай","de" to "Европа","sg" to "Сингапур","us" to "США","tw" to "Тайвань","in" to "Индия","i2" to "Индия (2)")
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun c(s:String)=Color.parseColor(s)
    private fun txt(s:String,size:Int,color:Int=Color.WHITE)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);gravity=Gravity.CENTER_VERTICAL}
    private fun bg(f:Boolean)=AirDesign.card(this,f)
    private fun card(title:String,sub:String="",enabled:Boolean=true,click:()->Unit):View{
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(13),dp(8),dp(13),dp(8));id=View.generateViewId();isFocusable=enabled;isClickable=enabled;isEnabled=enabled;background=bg(false);alpha=if(enabled)1f else .45f}
        val label=txt(title,17).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
        box.addView(label)
        val detail=txt(sub,12,c("#BCCDD9")).apply{maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END}
        if(sub.isNotBlank())box.addView(detail)
        box.setOnFocusChangeListener{_,f->box.background=bg(f);label.setTextColor(Color.WHITE);detail.setTextColor(c("#BCCDD9"))}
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
    private fun caption(s:String){content.addView(txt(s,17,c("#C6E3F0")).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(-1,dp(40)).apply{topMargin=dp(6)})}
    private fun frame(title:String,message:String){
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(30),dp(20),dp(30),dp(16));background=AirDesign.wallpaper()}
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
        favoriteOnly=intent.getBooleanExtra("favorites",false)
        showHome()
        if(intent.getBooleanExtra("configure",false))showAccounts()
    }
    private fun xGroup(model:String):String=when{
        model.contains(".vacuum.")->"clean"
        listOf(".airpurifier.",".aircondition.",".heater.",".fan.",".humidifier.",".thermostat.",".sensor_ht.").any{model.contains(it)}->"climate"
        listOf(".light.",".lamp.",".strip.").any{model.contains(it)}->"light"
        listOf(".plug.",".switch.",".outlet.").any{model.contains(it)}->"power"
        model.contains(".remote.")||model.contains(".ir.")->"remote"
        else->"other"
    }
    private fun tGroup(category:String):String=when(category){
        "sd","sdj"->"clean"
        "wk","wkf","qn","kt","fs","jsq","kqjhq","wsdcg"->"climate"
        "dj","dd","dc","fwd"->"light"
        "cz","pc","kg"->"power"
        "wnykq","ykq","infrared"->"remote"
        else->"other"
    }
    private fun showHome(message:String=""){
        generation++;busy=false;current=null;definition=null;values=emptyMap();transport="";page="main";accountPage=false
        val list=devices.filter{regionFilter==null||it.region in regionFilter.orEmpty()}
        val tiles=mutableListOf<HomeTile>()
        for(d in list){
            val kind=when{d.model.contains(".vacuum.")->"Робот-пылесос";d.model.contains(".airpurifier.")->"Очиститель воздуха";else->"Xiaomi Home"}
            tiles.add(HomeTile("x:"+d.region+":"+d.session.did,d.name,kind+" · "+(regions[d.region]?:d.region),xGroup(d.model)){open(d)})
        }
        val tuya=TuyaStore(this).devices()
        for(n in 0 until tuya.length()){
            val d=tuya.optJSONObject(n)?:continue
            val cat=d.optString("category");val name=d.optString("name","Устройство").let{if(it.equals("thermostat",true))"Термостат" else it}
            tiles.add(HomeTile("t:"+d.optString("id"),name,TuyaActivity.category(cat)+" · Smart Life",tGroup(cat)){startActivity(Intent(this,TuyaActivity::class.java).putExtra("device",d.optString("id")).putExtra("from_home",true))})
        }
        if(devices.none{it.model=="deerma.vacuum.a2404"} && VacuumConfig(this).host.isNotBlank() && (regionFilter==null||"ru" in regionFilter.orEmpty())){
            tiles.add(HomeTile("legacy:x70","Deerma X70","Робот-пылесос · локальное подключение","clean"){startActivity(Intent(this,VacuumActivity::class.java))})
        }
        if(homeFilter!="all"&&tiles.none{it.group==homeFilter})homeFilter="all"
        val visible=tiles.filter{(!favoriteOnly||dashboard.favorite(it.key))&&(roomFilter==null||dashboard.room(it.key)==roomFilter)&&(homeFilter=="all"||it.group==homeFilter)}
        val subtitle=if(tiles.isEmpty())"Подключите устройства в настройках" else "${visible.size} из ${tiles.size} устройств"+(if(favoriteOnly)" · Избранное" else "")+(roomFilter?.let{" · "+it}?:"")
        frame("Умный дом",message.ifBlank{subtitle})
        row(card(if(favoriteOnly)"♥ Избранное" else "♡ Избранное",if(favoriteOnly)"Показать все устройства" else "Частые устройства"){favoriteOnly=!favoriteOnly;showHome()},
            card("⌂ Комнаты",roomFilter?:"Все помещения"){chooseRoom(tiles)},
            card("▷ Сценарии","Smart Life",tuya.length()>0||TuyaStore(this).session()!=null){startActivity(Intent(this,TuyaActivity::class.java).putExtra("scenes",true))})
        val grouped=groups.keys.filter{group->visible.any{it.group==group}}
        for(chunk in grouped.chunked(4)){
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;setBaselineAligned(false)}
            for(group in chunk){
                val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
                col.addView(txt(groupIcon(group)+"  "+groups[group].orEmpty(),15,c("#DCEBFA")).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=2},LinearLayout.LayoutParams(-1,dp(36)))
                for(tile in visible.filter{it.group==group}.sortedBy{it.title.lowercase()}){
                    val cached=dashboard.summary(tile.key)
                    val detail=listOfNotNull(dashboard.room(tile.key).takeIf{it.isNotBlank()},cached?.let{"Последнее: "+it}?:tile.sub).joinToString(" · ")
                    val item=card((if(dashboard.favorite(tile.key))"♥ " else "")+tile.title,detail,click=tile.open)
                    item.setOnLongClickListener{tileOptions(tile);true}
                    col.addView(item,LinearLayout.LayoutParams(-1,dp(98)).apply{bottomMargin=dp(9)})
                }
                line.addView(col,LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(4),0,dp(4),0)})
            }
            repeat(4-chunk.size){line.addView(View(this),LinearLayout.LayoutParams(0,1,1f))}
            content.addView(line)
        }
        if(visible.isEmpty())caption(if(favoriteOnly)"Нет избранных. Удерживайте OK на карточке устройства." else "В выбранных разделах нет устройств")
        if(tiles.isEmpty())row(card("Подключить устройства","Xiaomi Home / Smart Life"){showAccounts()})
        row(card("Категории",if(homeFilter=="all")"Все" else groups[homeFilter].orEmpty()){chooseGroup(tiles)},card("Регионы",regionLabel()){chooseRegion()},card("⚙ Настройки дома","Аккаунты и подключения"){showAccounts()})
        row(card("← Главный экран","AirTV"){finish()})
    }
    private fun groupIcon(group:String)=when(group){"clean"->"◉";"climate"->"♨";"light"->"☼";"power"->"⏻";"remote"->"▷";else->"◇"}
    private fun chooseRoom(tiles:List<HomeTile>){
        val rooms=tiles.map{dashboard.room(it.key)}.filter{it.isNotBlank()}.distinct().sorted()
        val labels=listOf("Все помещения")+rooms
        AlertDialog.Builder(this).setTitle("Комнаты").setItems(labels.toTypedArray()){_,n->roomFilter=if(n==0)null else rooms[n-1];showHome()}.setNegativeButton("Закрыть",null).show()
    }
    private fun tileOptions(tile:HomeTile){
        AlertDialog.Builder(this).setTitle(tile.title).setItems(arrayOf(if(dashboard.favorite(tile.key))"Убрать из избранного" else "В избранное","Назначить комнату")){_,n->
            if(n==0){dashboard.setFavorite(tile.key,!dashboard.favorite(tile.key));showHome()}
            else{
                val input=EditText(this).apply{setText(dashboard.room(tile.key));hint="Например, Гостиная";isSingleLine=true;filters=arrayOf(android.text.InputFilter.LengthFilter(40))}
                AlertDialog.Builder(this).setTitle("Комната").setView(input).setPositiveButton("Сохранить"){_,_->dashboard.setRoom(tile.key,input.text.toString().trim());showHome()}.setNeutralButton("Без комнаты"){_,_->dashboard.setRoom(tile.key,"");showHome()}.setNegativeButton("Отмена",null).show()
            }
        }.setNegativeButton("Закрыть",null).show()
    }
    private fun chooseGroup(tiles:List<HomeTile>){
        val keys=listOf("all")+groups.keys.filter{k->tiles.any{it.group==k}}
        AlertDialog.Builder(this).setTitle("Категории устройств")
            .setSingleChoiceItems(keys.map{if(it=="all")"Все устройства" else groups[it].orEmpty()}.toTypedArray(),keys.indexOf(homeFilter)){dialog,n->homeFilter=keys[n];dialog.dismiss();showHome()}
            .setNegativeButton("Отмена",null).show()
    }
    private fun showAccounts(){
        generation++;current=null;accountPage=true
        val tuya=TuyaStore(this)
        frame("Настройки дома","Управление подключениями")
        row(card("← Умный дом"){showHome()},card("Xiaomi Home",if(devices.isEmpty())"Подключить" else "Обновить список · "+devices.size){connect()},
            card("Smart Life / Tuya",if(tuya.session()==null)"Подключить" else "Управление аккаунтом"){startActivity(Intent(this,TuyaActivity::class.java))})
        caption("Дополнительно")
        row(card("Регионы Xiaomi",regionLabel()){chooseRegion()},card("Сценарии Smart Life","В том числе ИК-пульты",tuya.session()!=null){startActivity(Intent(this,TuyaActivity::class.java).putExtra("scenes",true))},
            card("Deerma X70","Резервное ручное подключение"){startActivity(Intent(this,VacuumActivity::class.java))})
        caption("Обслуживание")
        row(card("Диагностика","Последний импорт"){AlertDialog.Builder(this).setTitle("Диагностика").setMessage(lastReport.ifBlank{"Выполните импорт устройств"}).setPositiveButton("Закрыть",null).show()},
            card("Отключить Xiaomi Home","Удалить импорт и сессию",devices.isNotEmpty()){AlertDialog.Builder(this).setTitle("Удалить подключение?").setMessage("Будут удалены импортированные устройства Xiaomi. Старое отдельное подключение X70 и Smart Life не изменятся.").setPositiveButton("Удалить"){_,_->store.clear();devices=emptyList();showAccounts()}.setNegativeButton("Отмена",null).show()})
    }
    override fun onResume(){super.onResume();if(::root.isInitialized&&current==null&&session==null){if(accountPage)showAccounts() else showHome()}}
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
        generation++;current=d;definition=null;values=emptyMap();transport="";page="main"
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
                runOnUiThread{if(alive(id,d)){definition=spec;values=result;transport=mode;busy=false;rememberSummary(d);render(d,if(mode=="LAN")"Подключено по Wi-Fi" else "Подключено через облако")}}
            }catch(e:Exception){
                val detail=if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else if(e is VacuumClient.ExchangeError)e.message.orEmpty() else e.message?.takeIf{it in listOf("Для модели нет публичной MIoT-спецификации","Спецификация не соответствует устройству","Устройство не вернуло доступных свойств")}?:e.javaClass.simpleName
                runOnUiThread{if(alive(id,d)){definition=spec;values=emptyMap();transport="";busy=false;render(d,"Не удалось получить состояние · "+detail)}}
            }
        }
    }
    private fun rememberSummary(d:XiaomiQrLogin.Device){
        val spec=definition?:return
        val names=if(d.model.contains(".vacuum."))listOf("status","battery-level") else if(d.model.contains(".airpurifier."))listOf("on","pm2.5-density") else listOf("on","temperature","status")
        val summary=names.mapNotNull{name->spec.properties.firstOrNull{it.name==name&&values.containsKey(it.siid to it.piid)}?.let{p->(if(name=="pm2.5-density")"PM2.5 " else "")+format(p,values[p.siid to p.piid])}}.joinToString(" · ")
        if(summary.isNotBlank())dashboard.setSummary("x:"+d.region+":"+d.session.did,summary)
    }
    private fun format(p:SmartSpec.Property,v:Any?):String{
        if(v==null)return "Нет данных"
        if(v is Boolean)return if(v)"Вкл." else "Выкл."
        val choice=p.choices.firstOrNull{it.value==v||(it.value is Number&&v is Number&&it.value.toDouble()==v.toDouble())}
        val unit=when(p.unit){"percentage"->"%";"celsius"->"°C";"microgram-per-cubic-meter"->"мкг/м³";"hours"->"ч";"minutes"->"мин";"seconds"->"с";"square-meter"->"м²";"meter"->"м";"pascal"->"Па";else->p.unit}
        return choice?.title?:v.toString()+(if(unit.isBlank())"" else " "+unit)
    }
    private fun isSupply(p:SmartSpec.Property):Boolean{
        val n=p.name.lowercase()
        return p.service.contains("filter")||listOf("brush-life","brush-hours","hypa-life","hypa-hours","mop-life","mop-hours","filter-life","filter-left","dust-bag","consumable","brush-left").any{n.contains(it)}
    }
    private fun mainProperty(p:SmartSpec.Property):Boolean=!isSupply(p)&&p.name in setOf("on","status","battery-level","charging-state","mode","fan-level","speed-level","brightness","color-temperature","pm2.5-density","pm10-density","relative-humidity","temperature","target-temperature","target-humidity","suction-level","suction-state","water-level","water-state","sweep-type","cleaning-time","cleaning-area","fault")
    private fun mainAction(a:SmartSpec.Action)=a.name!="start-dust-collection"
    private fun serviceTitle(spec:SmartSpec.Definition,service:String)=spec.serviceTitles[service]?:when(service){"air-purifier"->"Очиститель воздуха";"environment"->"Воздух";"battery"->"Аккумулятор";"vacuum","robot-cleaner"->"Уборка";"filter","filter-2"->"Фильтр";else->service}
    private fun propertyCard(d:XiaomiQrLogin.Device,p:SmartSpec.Property):View{
        val value=values[p.siid to p.piid]
        val editable=p.writable&&!busy&&transport.isNotBlank()
        return card(p.title,format(p,value)+(if(editable)" · Изменить" else ""),true){
            if(editable)edit(d,p,value) else AlertDialog.Builder(this).setTitle(p.title).setMessage(format(p,value)).setPositiveButton("Закрыть",null).show()
        }
    }
    private fun metric(label:String,value:String):View=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(8),dp(8),dp(8),dp(8));background=bg(false)
        addView(txt(label,14,c("#B3C9D7")).apply{gravity=Gravity.CENTER})
        addView(txt(value,30).apply{gravity=Gravity.CENTER;typeface=Typeface.DEFAULT_BOLD;maxLines=2})
    }
    private fun render(d:XiaomiQrLogin.Device,message:String){
        val vacuum=d.model.contains(".vacuum.")
        val purifier=d.model.contains(".airpurifier.")
        val subtitle=when(page){"supplies"->"Расходники";"settings"->"Настройки устройства";"diagnostics"->"Диагностика";else->message}
        frame(d.name,subtitle)
        if(page!="main"){
            row(card("← Управление"){page="main";render(d,connectionLabel())},card("↻ Обновить","Состояние устройства",!busy){load(d,automaticTransport)})
        }else row(card("← Устройства","К списку"){showHome()},card("↻ Обновить","Проверить состояние",!busy){load(d,true)},
            card("Настройки","Дополнительные функции",!busy){page="settings";render(d,connectionLabel())})
        val spec=definition
        if(page=="diagnostics"){
            caption("Подключение")
            row(card("Модель",d.model){AlertDialog.Builder(this).setTitle("Модель").setMessage(d.model).setPositiveButton("Закрыть",null).show()},
                card("Регион",regions[d.region]?:d.region){},card("Способ связи",connectionLabel()){})
            row(card("Проверить облако","Принудительный запрос",!busy){load(d,false)},card("Автоматически","Wi-Fi, затем облако",!busy){load(d,true)})
            if(message.isNotBlank())content.addView(txt(message,14))
            return
        }
        if(spec==null){
            if(page=="settings")row(card("Диагностика"){page="diagnostics";render(d,message)})
            return
        }
        if(page=="supplies"){
            val supplies=spec.properties.filter(::isSupply)
            if(supplies.isEmpty())caption("Устройство не передает данные о расходниках")
            for((service,props) in supplies.groupBy{it.service}){caption(serviceTitle(spec,service));rows(props.map{propertyCard(d,it)})}
            return
        }
        if(page=="settings"){
            row(card("Расходники","Фильтры, щетки, салфетки"){page="supplies";render(d,connectionLabel())},card("Диагностика","Модель и подключение"){page="diagnostics";render(d,message)})
            val more=spec.properties.filter{!mainProperty(it)&&!isSupply(it)}
            for((service,props) in more.groupBy{it.service}){caption(serviceTitle(spec,service));rows(props.map{propertyCard(d,it)})}
            val extra=spec.actions.filter{!mainAction(it)}
            if(extra.isNotEmpty()){caption("Обслуживание");rows(extra.map{a->card(a.title,"",!busy&&transport.isNotBlank()){confirm(a.title){send(d,a,null,null)}}})}
            return
        }
        if(spec.properties.isEmpty()&&spec.actions.isEmpty()){caption("Нет доступных стандартных функций для этой модели");return}
        val primary=spec.properties.filter(::mainProperty)
        val priority=if(vacuum)listOf("status","battery-level","cleaning-area","cleaning-time") else if(purifier)listOf("pm2.5-density","temperature","relative-humidity") else listOf("status","temperature","relative-humidity")
        val metrics=priority.mapNotNull{name->primary.firstOrNull{it.name==name&&values.containsKey(it.siid to it.piid)}}.take(3)
        if(metrics.isNotEmpty()){
            val line=LinearLayout(this)
            for(p in metrics)line.addView(metric(p.title,format(p,values[p.siid to p.piid])),LinearLayout.LayoutParams(0,dp(100),1f).apply{setMargins(dp(4),dp(6),dp(4),dp(6))})
            content.addView(line)
        }
        val actions=spec.actions.filter(::mainAction).sortedBy{a->when(a.name){"start-sweep","start-sweeping","start-clean","start-vacuum"->0;"pause-sweeping","pause-sweep"->1;"stop-sweeping","stop-sweep","stop-clean"->2;"start-charge","return-to-dock"->3;else->4}}
        if(actions.isNotEmpty()){caption("Управление");rows(actions.map{a->card(a.title,"",!busy&&transport.isNotBlank()){confirm(a.title){send(d,a,null,null)}}})}
        val controls=primary.filter{p->p !in metrics&&(p.name!="fault"||((values[p.siid to p.piid] as? Number)?.toDouble()?.let{it!=0.0}==true))}.sortedByDescending{it.writable}
        if(controls.isNotEmpty()){caption(if(vacuum)"Параметры уборки" else "Состояние и управление");rows(controls.map{propertyCard(d,it)})}
        if(vacuum){
            caption("Карты и уборки")
            row(card("Карта и маршрут","План помещения",!busy){vacuumDetails(d,spec,false)},card("История уборок","Предыдущие уборки",!busy){vacuumDetails(d,spec,true)},card("Расходники","Щетки, фильтр, салфетки",!busy){page="supplies";render(d,connectionLabel())})
        }else if(spec.properties.any(::isSupply))row(card("Расходники","Состояние фильтров"){page="supplies";render(d,connectionLabel())})
        if(primary.isEmpty()&&actions.isEmpty())caption("Дополнительные параметры доступны в настройках")
    }
    private fun connectionLabel()=when(transport){"LAN"->"Подключено по Wi-Fi";"Cloud"->"Подключено через облако";else->"Нет подтвержденного подключения"}
    private fun vacuumDetails(d:XiaomiQrLogin.Device,spec:SmartSpec.Definition,history:Boolean){
        if(busy)return
        val id=++generation
        busy=true;page=if(history)"history" else "map"
        frame(d.name,if(history)"Получаем историю из облака Xiaomi…" else "Получаем данные карты и маршрута…")
        row(card("← Назад","Управление"){generation++;busy=false;page="main";render(d,connectionLabel())})
        worker.execute{
            try{
                val result=if(history)VacuumRecords.history(d,spec,local(d),automaticTransport) else VacuumRecords.map(d,spec,local(d),automaticTransport)
                runOnUiThread{
                    if(!alive(id,d))return@runOnUiThread
                    busy=false
                    frame(d.name,result.note)
                    row(card("← Назад","Управление"){generation++;page="main";render(d,connectionLabel())},
                        card("↻ Обновить",if(history)"История уборок" else "Карта и маршрут"){vacuumDetails(d,spec,history)},
                        card("Диагностика","Технические сведения"){AlertDialog.Builder(this).setTitle("Диагностика").setMessage(d.model+" · "+(regions[d.region]?:d.region)+"\n"+result.records.filter{it.title.startsWith("Диагностика")}.joinToString("\n"){it.detail}.ifBlank{"Нет дополнительных сведений"}).setPositiveButton("Закрыть",null).show()})
                    result.floor?.let{bitmap->
                        caption("План помещения · белый круг — робот, зеленый квадрат — база (если переданы)")
                        content.addView(ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setImageBitmap(bitmap)},LinearLayout.LayoutParams(-1,dp(360)))
                    }
                    if(result.points.isNotEmpty()){
                        caption("Маршрут по полученным координатам; последняя точка — последнее известное положение")
                        content.addView(VacuumRecords.RouteView(this,result.points),LinearLayout.LayoutParams(-1,dp(300)))
                    }
                    for(record in result.records.filterNot{it.title.startsWith("Диагностика")}){
                        caption(record.title)
                        content.addView(txt(record.detail,16,c("#D4E7F5")),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
                    }
                }
            }catch(e:Exception){runOnUiThread{if(alive(id,d)){busy=false;page="main";render(d,"Не удалось получить данные · "+(if(e is XiaomiQrLogin.LoginError)e.message.orEmpty() else e.javaClass.simpleName))}}}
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
                runOnUiThread{if(alive(id,d)){values=fresh;transport=mode;busy=false;rememberSummary(d);render(d,"Команда подтверждена · "+(if(mode=="LAN")"Wi-Fi" else "облако Xiaomi"))}}
            }catch(e:Exception){
                val detail=if(e is XiaomiQrLogin.LoginError||e is VacuumClient.ExchangeError)e.message.orEmpty() else e.javaClass.simpleName
                runOnUiThread{if(alive(id,d)){busy=false;transport="";values=emptyMap();render(d,(if(acknowledged)"Команда принята, статус не получен" else "Команда не подтверждена")+" · "+detail)}}
            }
        }
    }
    override fun onBackPressed(){val d=current;if(d!=null&&page!="main"){if(page=="history"||page=="map"){generation++;busy=false};page="main";render(d,connectionLabel())}else if(d!=null||accountPage)showHome() else super.onBackPressed()}
    override fun onDestroy(){generation++;session?.cancel();qrDialog?.dismiss();worker.shutdownNow();super.onDestroy()}
}
