package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.InputType
import java.util.concurrent.Executors

class VacuumActivity:Activity(){
    private val config by lazy{VacuumConfig(this)}
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var status:TextView
    private lateinit var battery:TextView
    private lateinit var info:TextView
    private val commands=mutableListOf<View>()
    private lateinit var refresh:View
    private lateinit var setup:View
    private var busy=false
    private var verified=false
    private var qrSession:XiaomiQrLogin?=null
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun c(s:String)=Color.parseColor(s)
    private fun text(s:String,size:Int,color:Int=Color.WHITE)=TextView(this).apply{
        text=s;textSize=size.toFloat();setTextColor(color);gravity=Gravity.CENTER_VERTICAL
    }
    private fun style(focus:Boolean)=GradientDrawable().apply{
        cornerRadius=dp(14).toFloat();setColor(if(focus)c("#D6E8F4") else c("#304555"))
        if(focus)setStroke(dp(2),Color.WHITE)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(36),dp(24),dp(36),dp(24));setBackgroundColor(c("#142530"))}
        val head=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        head.addView(ImageView(this).apply{setImageResource(R.drawable.vacuum_icon)},LinearLayout.LayoutParams(dp(54),dp(54)))
        head.addView(text("Deerma X70",28).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,dp(56),1f).apply{marginStart=dp(16)})
        battery=text("— %",26);head.addView(battery)
        root.addView(head)
        status=text("Не подключен",20,c("#D2E7F5"))
        root.addView(status,LinearLayout.LayoutParams(-1,dp(40)))
        info=text("Локальная сеть · Xiaomi Home",13,c("#B3C9D7"))
        root.addView(info,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
        val sc=ScrollView(this).apply{isFillViewport=true;isFocusable=false;isVerticalScrollBarEnabled=false}
        val grid=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        fun card(title:String,subtitle:String,action:()->Unit):View{
            val v=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(14),dp(8),dp(14),dp(8));isFocusable=true;isClickable=true;id=View.generateViewId()}
            val label=text(title,18).apply{typeface=Typeface.DEFAULT_BOLD}
            val sub=text(subtitle,12,c("#BCCDD9"))
            v.addView(label);v.addView(sub);v.background=style(false)
            v.setOnFocusChangeListener{_,f->v.background=style(f);label.setTextColor(if(f)c("#162A38") else Color.WHITE);sub.setTextColor(if(f)c("#374C60") else c("#BCCDD9"))}
            v.setOnClickListener{action()}
            return v
        }
        fun row(vararg views:View){
            val line=LinearLayout(this)
            for(v in views)line.addView(v,LinearLayout.LayoutParams(0,dp(82),1f).apply{setMargins(dp(4),dp(4),dp(4),dp(4))})
            grid.addView(line)
        }
        fun command(name:String,detail:String,siid:Int,aiid:Int):View=card(name,detail){
            if(verified&&!busy)send(siid,aiid)
        }.also{commands.add(it)}
        row(command("▶ Начать","Текущий режим",2,1),command("■ Остановить","Остановить уборку",2,2),command("⌂ На базу","Вернуться на зарядку",3,1))
        row(command("Сухая уборка","Только пылесос",2,3),command("Влажная уборка","Только мойка",2,6),command("Комбинированная","Пылесос и мойка",2,5))
        refresh=card("↻ Обновить","Проверить связь"){read()}
        setup=card("⚙ Подключение","Wi-Fi или облако"){configure()}
        row(refresh,setup,card("← Назад","Вернуться в AirTV"){finish()})
        sc.addView(grid);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
        state()
        if(intent.getBooleanExtra("configure",false)||(config.cloud()==null&&(config.host.isBlank()||config.token()==null))){setup.requestFocus();configure()}else{refresh.requestFocus();read()}
    }
    private fun state(){
        for(v in commands){v.isEnabled=verified&&!busy;v.isFocusable=verified&&!busy;v.alpha=if(v.isEnabled)1f else .38f}
        refresh.isEnabled=!busy;setup.isEnabled=!busy
    }
    private fun configure(){
        if(busy)return
        AlertDialog.Builder(this).setTitle("Подключение Deerma X70")
            .setItems(arrayOf("Управление через облако Xiaomi (QR)","Локальный токен через QR","Ввести IP и токен вручную","Забыть подключение")){_,i->when(i){0->cloudLogin(true);1->cloudLogin(false);2->manualConfig();3->{config.clear();verified=false;status.text="Не подключен";battery.text="— %";info.text="Выберите способ подключения";state()}}}
            .setNegativeButton("Отмена",null).show()
    }
    private fun manualConfig(){
        if(busy)return
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        val ip=EditText(this).apply{hint="IP-адрес пылесоса";setText(config.host);isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT}
        val token=EditText(this).apply{hint=if(config.token()!=null)"Токен сохранен — оставьте пустым" else "Токен (32 символа)";isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD}
        box.addView(ip);box.addView(token)
        val dialog=AlertDialog.Builder(this).setTitle("Подключение Deerma X70").setView(box)
            .setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null)
            .setNeutralButton("Забыть устройство"){_,_->config.clear();verified=false;status.text="Не подключен";battery.text="— %";info.text="Локальная сеть · Xiaomi Home";state()}.create()
        dialog.setOnShowListener{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val host=ip.text.toString().trim()
                val secret=token.text.toString().trim().ifBlank{config.token().orEmpty()}
                val parts=host.split(".")
                if(parts.size!=4||parts.any{it.toIntOrNull()?.let{n->n in 0..255}!=true}){ip.error="Введите IPv4";return@setOnClickListener}
                if(!secret.matches(Regex("[0-9a-fA-F]{32}"))){token.error="Нужно 32 hex-символа";return@setOnClickListener}
                try{config.save(host,secret);config.clearCloud();dialog.dismiss();verified=false;read()}
                catch(_:Exception){Toast.makeText(this,"Не удалось безопасно сохранить токен",Toast.LENGTH_LONG).show()}
            }
        }
        dialog.show()
    }
    private fun cloudLogin(useCloud:Boolean){
        if(busy)return
        val session=XiaomiQrLogin()
        qrSession=session
        busy=true;state()
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(18),dp(8),dp(18),dp(8))}
        val message=text("Получаем QR-код Xiaomi…",16).apply{gravity=Gravity.CENTER}
        val qr=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="QR-код Xiaomi Home"}
        box.addView(message,LinearLayout.LayoutParams(-1,-2))
        box.addView(qr,LinearLayout.LayoutParams(dp(220),dp(220)))
        val dialog=AlertDialog.Builder(this).setTitle("Xiaomi Home · Поиск устройств").setView(box).setNegativeButton("Отмена",null).create()
        dialog.setOnDismissListener{session.cancel();if(qrSession===session){qrSession=null;busy=false;state()}}
        dialog.show()
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        worker.execute{
            try{
                val devices=session.fetch({bitmap->runOnUiThread{
                    if(qrSession===session&&dialog.isShowing){
                        qr.setImageBitmap(bitmap)
                        message.text="Отсканируйте камерой iPhone и подтвердите вход на сайте Xiaomi."
                    }
                }},{stage->runOnUiThread{if(qrSession===session&&dialog.isShowing){qr.visibility=View.GONE;message.text=stage}}})
                runOnUiThread{
                    if(qrSession!==session||!dialog.isShowing||isFinishing||isDestroyed)return@runOnUiThread
                    dialog.dismiss()
                    if(devices.isEmpty())AlertDialog.Builder(this).setTitle("X70 не найден")
                        .setMessage("X70 не найден. Проверьте ID аккаунта в Xiaomi Home.\n\n"+session.diagnostics)
                        .setPositiveButton("Вручную"){_,_->manualConfig()}.setNegativeButton("Закрыть",null).show()
                    else if(devices.size==1)confirmDevice(devices[0],useCloud)
                    else AlertDialog.Builder(this).setTitle("Выберите пылесос")
                        .setItems(devices.map{it.name+" · "+it.region+" · "+it.ip}.toTypedArray()){_,n->confirmDevice(devices[n],useCloud)}.setNegativeButton("Отмена",null).show()
                }
            }catch(e:Exception){
                runOnUiThread{
                    if(qrSession!==session||!dialog.isShowing||isFinishing||isDestroyed)return@runOnUiThread
                    dialog.dismiss()
                    AlertDialog.Builder(this).setTitle("Вход не выполнен")
                        .setMessage(if(e is XiaomiQrLogin.LoginError)e.message else "Не удалось связаться с Xiaomi. Проверьте сеть и повторите вход.")
                        .setPositiveButton("Повторить"){_,_->cloudLogin(useCloud)}.setNeutralButton("Вручную"){_,_->manualConfig()}.setNegativeButton("Отмена",null).show()
                }
            }
        }
    }
    private fun confirmDevice(device:XiaomiQrLogin.Device,useCloud:Boolean){
        if(useCloud){
            AlertDialog.Builder(this).setTitle(device.name+" · Облако Xiaomi")
                .setMessage("IP и локальный токен не требуются. Разрешить сохранить облачную сессию Xiaomi в зашифрованном виде на приставке для управления после перезапуска? Удалить ее можно в меню «Забыть подключение».")
                .setPositiveButton("Разрешить и подключить"){_,_->
                    try{config.saveCloud(device.session);verified=false;read()}
                    catch(_:Exception){Toast.makeText(this,"Не удалось сохранить сессию",Toast.LENGTH_LONG).show()}
                }.setNegativeButton("Отмена",null).show()
            return
        }
        if(device.token.isBlank()){
            AlertDialog.Builder(this).setTitle("Локальный токен недоступен").setMessage("Попробуйте управление через облако Xiaomi.")
                .setPositiveButton("Облако"){_,_->confirmDevice(device,true)}.setNegativeButton("Отмена",null).show()
            return
        }
        val input=EditText(this).apply{hint="IP-адрес пылесоса";setText(device.ip.ifBlank{config.host.ifBlank{"192.168.1.123"}});isSingleLine=true;inputType=InputType.TYPE_CLASS_TEXT}
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        box.addView(text("Токен получен · регион "+device.region+". Проверьте IP пылесоса.",16))
        box.addView(input)
        val dialog=AlertDialog.Builder(this).setTitle(device.name).setView(box).setPositiveButton("Подключить",null).setNegativeButton("Отмена",null).create()
        dialog.setOnShowListener{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val ip=input.text.toString().trim()
                val parts=ip.split(".")
                if(parts.size!=4||parts.any{it.toIntOrNull()?.let{n->n in 0..255}!=true}){input.error="Введите IPv4";return@setOnClickListener}
                try{config.save(ip,device.token);config.clearCloud();dialog.dismiss();verified=false;read()}
                catch(_:Exception){Toast.makeText(this,"Не удалось безопасно сохранить токен",Toast.LENGTH_LONG).show()}
            }
        }
        dialog.show()
    }
    private fun read(){
        execute(null)
    }
    private fun send(siid:Int,aiid:Int){
        execute(siid to aiid)
    }
    private fun execute(action:Pair<Int,Int>?){
        if(busy)return
        val host=config.host
        val secret=config.token()
        val cloud=config.cloud()
        if(cloud==null&&(host.isBlank()||secret==null)){configure();return}
        busy=true;status.text=if(action==null)"Проверяем подключение…" else "Отправляем команду…";state()
        worker.execute{
            var acknowledged=false
            try{
                val (mode,charge)=if(cloud!=null){
                    android.util.Log.i("AirTVVacuum","Cloud status/action, region "+cloud.region)
                    val client=XiaomiQrLogin()
                    if(action!=null){client.cloudAction(cloud,action.first,action.second);acknowledged=true}
                    client.cloudStatus(cloud)
                }else{
                    val client=VacuumClient(host,requireNotNull(secret))
                    if(action!=null){client.action(action.first,action.second);acknowledged=true}
                    client.status()
                }
                runOnUiThread{
                    if(isDestroyed||isFinishing)return@runOnUiThread
                    busy=false;verified=true;state()
                    val modes=listOf("Спит","Готов к уборке","Пауза","Возвращается на базу","Заряжается","Сухая уборка","Комбинированная уборка","Влажная уборка","Обновление","Мойка салфеток","Сушка","Сбор пыли","Возвращение на подзарядку","Подзарядка","Сначала сухая, затем влажная","Построение карты")
                    status.text=mode?.let{modes.getOrNull(it)?:"Состояние $it"}?:"Состояние неизвестно"
                    battery.text=charge?.let{"$it %"}?:"— %"
                    val transport=if(cloud!=null)"облако Xiaomi · "+cloud.region else "Wi-Fi · $host"
                    info.text=if(acknowledged)"Команда принята · "+transport else "Подключен · "+transport
                }
            }catch(e:Exception){
                runOnUiThread{
                    if(isDestroyed||isFinishing)return@runOnUiThread
                    busy=false;verified=false;state();battery.text="— %"
                    status.text=if(acknowledged)"Команда принята, статус не получен" else if(action!=null)"Команда не подтверждена" else "Нет подключения"
                    val frame=e.stackTrace.firstOrNull{it.className.startsWith("dev.airtv.launcher.")}
                    val where=frame?.let{it.className.substringAfterLast('.')+":"+it.lineNumber}.orEmpty()
                    android.util.Log.w("AirTVVacuum",(if(cloud!=null)"Cloud" else "LAN")+" "+e.javaClass.simpleName+" "+where)
                    info.text=when(e){
                        is VacuumClient.ExchangeError->e.message.orEmpty()
                        is java.net.SocketTimeoutException->"Нет ответа: проверьте IP, токен и поддержку MiIO"
                        is XiaomiQrLogin.LoginError->e.message.orEmpty()
                        is IllegalStateException,is IllegalArgumentException->if(cloud==null)e.message?.takeIf{it.startsWith("MiIO:")||it in listOf("Токен не подходит","Некорректный ответ устройства","Ответ не соответствует запросу","MIoT недоступен")} ?: "Локальный обмен: "+e.javaClass.simpleName else "Ошибка облачного обмена"
                        else->(if(cloud!=null)"Облако: " else "MiIO: ")+e.javaClass.simpleName+" · "+where
                    }
                }
            }
        }
    }
    override fun onDestroy(){qrSession?.cancel();qrSession=null;worker.shutdownNow();super.onDestroy()}
}
