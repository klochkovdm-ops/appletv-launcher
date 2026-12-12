package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** One on-demand control panel. No audio capture, permanent service or background polling. */
internal class LampanControlDialog(private val activity:Activity,private val back:()->Unit){
    private val uri=Uri.parse("content://com.egron.lampan.tv.control")
    private val pkg="com.egron.lampan.tv"
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var dialog:Dialog
    private lateinit var state:TextView
    private lateinit var speaker:TextView
    private lateinit var level:TextView
    private lateinit var minus:TextView
    private lateinit var plus:TextView
    private lateinit var stop:TextView
    private var pending=false
    private var closed=false
    private var confirmation:AlertDialog?=null
    private val poll=Runnable{refresh()}
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun color(s:String)=Color.parseColor(s)
    private fun background(focused:Boolean=false)=GradientDrawable(GradientDrawable.Orientation.TL_BR,
        if(focused)intArrayOf(color("#234F7B"),color("#14345C")) else intArrayOf(color("#20344E"),color("#111F32"))).apply{
        cornerRadius=dp(16).toFloat()
        setStroke(dp(if(focused)2 else 1),color(if(focused)"#9ADFFF" else "#425874"))
    }
    private fun text(value:String,size:Int)=TextView(activity).apply{
        text=value;textSize=size.toFloat();setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL
        typeface=Typeface.create("sans-serif",Typeface.NORMAL)
    }
    private fun button(title:String,click:()->Unit)=text(title,17).apply{
        id=View.generateViewId();gravity=Gravity.CENTER;isFocusable=true;isClickable=true
        background=this@LampanControlDialog.background()
        setOnFocusChangeListener{_,f->background=this@LampanControlDialog.background(f)}
        setOnClickListener{click()}
    }
    private fun enable(v:TextView,enabled:Boolean){v.isEnabled=enabled;v.isFocusable=enabled;v.alpha=if(enabled)1f else .45f}
    private fun controls(active:Boolean,busy:Boolean,volume:Int){
        enable(minus,active&&!busy&&volume>0)
        enable(plus,active&&!busy&&volume<100)
        enable(stop,active&&!busy)
    }
    private fun row(parent:LinearLayout,vararg items:View){
        val r=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL}
        for(v in items)r.addView(v,LinearLayout.LayoutParams(0,dp(54),1f).apply{setMargins(dp(4),dp(5),dp(4),dp(5))})
        parent.addView(r)
    }
    fun show(){
        if(activity.isFinishing||activity.isDestroyed){worker.shutdownNow();return}
        dialog=Dialog(activity)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val panel=LinearLayout(activity).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(16),dp(20),dp(18))
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(color("#172A43"),color("#0A1424"))).apply{cornerRadius=dp(20).toFloat()}
        }
        panel.addView(text("Lampan TV",26).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(-1,dp(40)))
        state=text("Проверяем подключение…",16)
        speaker=text("",14).apply{setTextColor(color("#C5D9EF"));maxLines=3}
        panel.addView(state);panel.addView(speaker,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
        panel.addView(text("Громкость AirPlay",14).apply{setTextColor(color("#C5D9EF"));gravity=Gravity.CENTER})
        level=text("—",42).apply{gravity=Gravity.CENTER;typeface=Typeface.DEFAULT_BOLD}
        panel.addView(level,LinearLayout.LayoutParams(-1,dp(66)))
        minus=button("− 5%"){command("adjust",-5)}
        plus=button("+ 5%"){command("adjust",5)}
        row(panel,minus,plus)
        stop=button("Остановить"){
            if(pending||closed)return@button
            confirmation=AlertDialog.Builder(activity).setTitle("Остановить AirPlay?").setMessage("Трансляция звука на колонку будет отключена.")
                .setPositiveButton("Остановить"){_,_->command("stop")}.setNegativeButton("Отмена",null).create()
            confirmation?.show()
        }
        val open=button("Открыть Lampan"){openApp()}
        row(panel,stop,open)
        val backButton=button("← Центр управления"){dialog.dismiss();back()}
        row(panel,backButton)
        controls(false,true,0)
        dialog.setContentView(panel)
        dialog.setOnCancelListener{handler.post{if(!activity.isFinishing&&!activity.isDestroyed)back()}}
        dialog.setOnDismissListener{closed=true;handler.removeCallbacks(poll);confirmation?.dismiss();worker.shutdownNow()}
        dialog.show()
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(dp(440),(activity.resources.displayMetrics.widthPixels*.66f).toInt()),-2)
            setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
            setDimAmount(.45f)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        open.requestFocus();refresh()
    }
    private fun openApp(){
        val i=activity.packageManager.getLeanbackLaunchIntentForPackage(pkg)?:activity.packageManager.getLaunchIntentForPackage(pkg)
        if(i==null){Toast.makeText(activity,"Lampan TV не установлен",Toast.LENGTH_SHORT).show();return}
        try{dialog.dismiss();activity.startActivity(i)}catch(_:Exception){Toast.makeText(activity,"Не удалось открыть Lampan TV",Toast.LENGTH_SHORT).show()}
    }
    private fun schedule(delay:Long=1500){
        if(!closed){handler.removeCallbacks(poll);handler.postDelayed(poll,delay)}
    }
    private fun refresh(){
        if(closed||pending||activity.isFinishing||activity.isDestroyed)return
        pending=true
        worker.execute{
            val result=runCatching{activity.contentResolver.call(uri,"state",null,null)}
            handler.post{
                if(closed)return@post
                pending=false
                val b=result.getOrNull()
                if(b==null||b.getInt("version")!=1){
                    state.text="Нет связи с Lampan TV"
                    speaker.text="Для встроенного управления установите совместимую версию Lampan TV (test13 или новее)."
                    level.text="—";controls(false,true,0)
                    schedule(4000)
                }else{
                    val active=b.getBoolean("active")
                    val busy=b.getBoolean("busy")
                    val volume=b.getInt("volume",0).coerceIn(0,100)
                    state.text=if(busy)"Подключение / восстановление…" else if(active)"● Трансляция активна" else "Трансляция выключена"
                    state.setTextColor(color(if(active&&!busy)"#73E6BE" else "#DCEBFA"))
                    val names=b.getStringArrayList("receivers").orEmpty()
                    speaker.text=if(names.isNotEmpty())names.joinToString(", ")+" · "+b.getString("protocol","") else "Для запуска откройте Lampan TV."
                    level.text=if(active)"$volume%" else "—"
                    controls(active,busy,volume)
                    schedule()
                }
            }
        }
    }
    private fun command(method:String,delta:Int=0){
        if(closed||pending)return
        pending=true;handler.removeCallbacks(poll);controls(false,true,0)
        state.text="Передаем команду…"
        worker.execute{
            val accepted=runCatching{activity.contentResolver.call(uri,method,null,Bundle().apply{putInt("delta",delta)})?.getBoolean("accepted")==true}.getOrDefault(false)
            handler.post{
                if(closed)return@post
                pending=false
                state.text=if(accepted)"Команда передана · проверяем состояние" else "Команда не принята"
                schedule(1000)
            }
        }
    }
}
