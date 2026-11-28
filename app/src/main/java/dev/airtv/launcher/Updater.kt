package dev.airtv.launcher
import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.net.URL
import java.io.File

class Updater(private val activity:Activity){
    private var busy=false
    private fun ui(block:()->Unit)=activity.runOnUiThread { if(!activity.isFinishing && !activity.isDestroyed) block() }
    private fun toast(s:String)=Toast.makeText(activity,s,Toast.LENGTH_LONG).show()
    private fun connection(url:String)=URL(url).openConnection().apply { connectTimeout=15000;readTimeout=30000;setRequestProperty("User-Agent","AirTV") }
    private fun newer(a:String,b:String):Boolean{
        val x=a.removePrefix("v").split(".").map{it.toIntOrNull()?:0}
        val y=b.removePrefix("v").split(".").map{it.toIntOrNull()?:0}
        for(i in 0 until maxOf(x.size,y.size)){val d=x.getOrElse(i){0}.compareTo(y.getOrElse(i){0});if(d!=0)return d>0}
        return false
    }
    fun check(manual:Boolean){
        if(busy)return
        busy=true
        if(manual)toast("Проверка обновлений…")
        Thread{
            try{
                val json=JSONObject(connection("https://api.github.com/repos/klochkovdm-ops/appletv-launcher/releases/latest").getInputStream().bufferedReader().use{it.readText()})
                val version=json.getString("tag_name")
                val current=activity.packageManager.getPackageInfo(activity.packageName,0).versionName?:"0"
                val assets=json.getJSONArray("assets")
                var url=""
                for(i in 0 until assets.length()){val a=assets.getJSONObject(i);if(a.getString("name")=="AirTV.apk")url=a.getString("browser_download_url")}
                ui{busy=false;if(newer(version,current)&&url.startsWith("https://github.com/klochkovdm-ops/appletv-launcher/releases/download/")){
                    AlertDialog.Builder(activity).setTitle("Доступно обновление "+version).setMessage("Текущая версия: "+current).setPositiveButton("Скачать и установить"){_,_->download(url)}.setNegativeButton("Позже",null).show()
                }else if(manual)toast("Установлена актуальная версия: "+current)}
            }catch(e:Exception){ui{busy=false;if(manual)toast("Не удалось проверить обновления")}}
        }.start()
    }
    private fun download(url:String){
        if(!activity.packageManager.canRequestPackageInstalls()){
            AlertDialog.Builder(activity).setTitle("Разрешение установки").setMessage("Разрешите AirTV устанавливать приложения, затем повторите обновление.").setPositiveButton("Настройки"){_,_->activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.packageName)))}.setNegativeButton("Отмена",null).show();return
        }
        if(busy)return
        busy=true
        val progress=ProgressDialog(activity).apply{setMessage("Скачивание обновления…");setCancelable(false);show()}
        Thread{
            try{
                val file=File(activity.cacheDir,"AirTV.apk")
                connection(url).getInputStream().use{input->file.outputStream().use{input.copyTo(it)}}
                val info=activity.packageManager.getPackageArchiveInfo(file.path,0)?:error("Invalid APK")
                require(info.packageName==activity.packageName)
                require(info.longVersionCode>activity.packageManager.getPackageInfo(activity.packageName,0).longVersionCode)
                ui{busy=false;progress.dismiss();try{val uri=FileProvider.getUriForFile(activity,activity.packageName+".updates",file);activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}catch(e:Exception){toast("Не удалось открыть установщик")}}
            }catch(e:Exception){ui{busy=false;progress.dismiss();toast("Ошибка скачивания или проверки APK")}}
        }.start()
    }
}
