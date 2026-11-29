package dev.airtv.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/** Local recent launch history; usage events are optional and queried only on demand. */
class TaskHistory(private val context:Context){
    private val prefs=context.getSharedPreferences("recent_tasks",Context.MODE_PRIVATE)
    fun record(pkg:String){
        if(pkg==context.packageName)return
        prefs.edit().putLong(pkg,System.currentTimeMillis()).apply()
    }
    fun hasUsageAccess():Boolean{
        return try{
            val ops=context.getSystemService(AppOpsManager::class.java)
            ops?.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),context.packageName)==AppOpsManager.MODE_ALLOWED
        }catch(_:Exception){false}
    }
    fun recent():Map<String,Long>{
        val now=System.currentTimeMillis()
        val start=now-24L*60*60*1000
        val result=mutableMapOf<String,Long>()
        for((pkg,value) in prefs.all){
            if(value is Long && value>=start)result[pkg]=value
        }
        if(hasUsageAccess())try{
            val events=context.getSystemService(UsageStatsManager::class.java)?.queryEvents(start,now)
            val event=UsageEvents.Event()
            while(events!=null && events.hasNextEvent()){
                events.getNextEvent(event)
                if(event.eventType==UsageEvents.Event.MOVE_TO_FOREGROUND){
                    val pkg=event.packageName?:continue
                    if(pkg!=context.packageName)result[pkg]=maxOf(result[pkg]?:0,event.timeStamp)
                }
            }
        }catch(_:Exception){}
        return result
    }
}
