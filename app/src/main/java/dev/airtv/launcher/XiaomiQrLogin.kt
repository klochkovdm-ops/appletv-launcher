package dev.airtv.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject
import java.net.URL
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URLEncoder
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.nio.ByteBuffer

/** One-time user-authorized sign-in. Protocol reference:
 * https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor (MIT).
 * Only Xiaomi HTTPS endpoints; session storage is opt-in in VacuumConfig.
 */
internal class XiaomiQrLogin{
    class LoginError(message:String):Exception(message)
    class Session(val uid:String,val security:String,val serviceToken:String,val region:String,val did:String)
    class Device(val name:String,val ip:String,val token:String,val region:String,val session:Session,val model:String="deerma.vacuum.a2404",val type:String="")
    var diagnostics=""
        private set
    private class Response(val code:Int,val bytes:ByteArray){
        fun text()=String(bytes,Charsets.UTF_8)
    }
    private val cookies=CookieManager(null,CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    private val random=SecureRandom()
    @Volatile private var canceled=false
    @Volatile private var connection:HttpsURLConnection?=null
    private var uid=""
    private var security=""
    private var serviceToken=""
    private val agent="AirTV-"+java.util.UUID.randomUUID().toString().take(12)+" APP/com.xiaomi.mihome APPV/10.5.201"
    fun cancel(){canceled=true;connection?.disconnect()}
    private fun checkActive(){if(canceled||Thread.currentThread().isInterrupted)throw LoginError("Вход отменен")}
    private fun trusted(u:URL):Boolean{
        val host=u.host.lowercase(java.util.Locale.ROOT)
        return u.protocol=="https" && u.userInfo==null && (u.port==-1||u.port==443) &&
            (host=="xiaomi.com"||host.endsWith(".xiaomi.com")||host=="mi.com"||host.endsWith(".mi.com")||
            host=="mi-img.com"||host.endsWith(".mi-img.com"))
    }
    private fun request(url:String,method:String="GET",headers:Map<String,String> = emptyMap(),timeout:Int=15000,body:String?=null):Response{
        var next=URL(url)
        repeat(5){
            checkActive()
            if(!trusted(next))throw LoginError("Xiaomi вернул неподдерживаемый адрес")
            val conn=next.openConnection() as HttpsURLConnection
            connection=conn
            try{
                conn.instanceFollowRedirects=false
                conn.connectTimeout=10000;conn.readTimeout=timeout;conn.requestMethod=method
                conn.setRequestProperty("Accept-Encoding","identity")
                conn.setRequestProperty("User-Agent",agent)
                for((k,v) in cookies.get(next.toURI(),emptyMap()))if(v.isNotEmpty())conn.setRequestProperty(k,v.joinToString("; "))
                for((k,v) in headers)conn.setRequestProperty(k,v)
                if(method=="POST"){
                    val bytes=body?.toByteArray(Charsets.UTF_8)?:ByteArray(0)
                    conn.doOutput=true;conn.setFixedLengthStreamingMode(bytes.size);conn.outputStream.use{it.write(bytes)}
                }
                val code=conn.responseCode
                cookies.put(next.toURI(),conn.headerFields.filterKeys{it!=null})
                if(code in listOf(301,302,303,307,308)){
                    val loc=conn.getHeaderField("Location")?:throw LoginError("Ошибка перенаправления Xiaomi")
                    if(method=="POST")throw LoginError("Неожиданное перенаправление API Xiaomi")
                    next=URL(next,loc)
                }else{
                    val stream=if(code>=400)conn.errorStream else conn.inputStream
                    val out=ByteArrayOutputStream()
                    stream?.use{
                        val buf=ByteArray(8192)
                        while(true){
                            checkActive()
                            val n=it.read(buf);if(n<0)break
                            if(out.size()+n>4*1024*1024)throw LoginError("Ответ Xiaomi слишком большой")
                            out.write(buf,0,n)
                        }
                    }
                    return Response(code,out.toByteArray())
                }
            }finally{connection=null;conn.disconnect()}
        }
        throw LoginError("Слишком много перенаправлений Xiaomi")
    }
    private fun encode(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun form(m:Map<String,String>)=m.entries.joinToString("&"){encode(it.key)+"="+encode(it.value)}
    private fun json(s:String)=JSONObject(s.trim().removePrefix("&&&START&&&").trim())
    private fun b64(b:ByteArray)=Base64.encodeToString(b,Base64.NO_WRAP)
    private fun decode(s:String)=Base64.decode(s,Base64.DEFAULT)
    private fun hash(algorithm:String,data:ByteArray)=MessageDigest.getInstance(algorithm).digest(data)
    private fun rc4(key:ByteArray,input:ByteArray):ByteArray{
        val s=IntArray(256){it}
        var j=0
        for(i in 0..255){
            j=(j+s[i]+(key[i%key.size].toInt() and 255)) and 255
            val v=s[i];s[i]=s[j];s[j]=v
        }
        var i=0;j=0
        val out=ByteArray(input.size)
        for(n in 0 until 1024+input.size){
            i=(i+1) and 255;j=(j+s[i]) and 255
            val v=s[i];s[i]=s[j];s[j]=v
            if(n>=1024)out[n-1024]=(input[n-1024].toInt() xor s[(s[i]+s[j]) and 255]).toByte()
        }
        return out
    }
    private fun sign(path:String,fields:Map<String,String>,nonce:String):String{
        val parts=mutableListOf("POST",path)
        for((k,v) in fields)parts.add("$k=$v")
        parts.add(nonce)
        return b64(hash("SHA-1",parts.joinToString("&").toByteArray(Charsets.UTF_8)))
    }
    private fun apiResult(region:String,path:String,data:JSONObject,formBody:Boolean=false):Any{
        checkActive()
        val nonceBytes=ByteBuffer.allocate(12).put(ByteArray(8).also{random.nextBytes(it)}).putInt((System.currentTimeMillis()/60000).toInt()).array()
        val key=hash("SHA-256",decode(security)+nonceBytes)
        val signed=b64(key)
        val fields=linkedMapOf("data" to data.toString())
        fields["rc4_hash__"]=sign(path,fields,signed)
        for(k in fields.keys.toList())fields[k]=b64(rc4(key,fields.getValue(k).toByteArray(Charsets.UTF_8)))
        fields["signature"]=sign(path,fields,signed)
        fields["ssecurity"]=security;fields["_nonce"]=b64(nonceBytes)
        val response=request("https://"+(if(region=="cn")"" else "$region.")+"api.io.mi.com/app"+path+(if(formBody)"" else "?"+form(fields)),"POST",mapOf(
            "Content-Type" to "application/x-www-form-urlencoded",
            "x-xiaomi-protocal-flag-cli" to "PROTOCAL-HTTP2",
            "MIOT-ENCRYPT-ALGORITHM" to "ENCRYPT-RC4",
            "Cookie" to "userId=$uid; serviceToken=$serviceToken; yetAnotherServiceToken=$serviceToken; locale=ru_RU; timezone=GMT+03:00; channel=MI_APP_STORE"
        ),body=if(formBody)form(fields) else null)
        if(response.code!=200)throw LoginError("Облако Xiaomi недоступно (HTTP "+response.code+")")
        val raw=response.text().trim()
        val parsed=try{if(raw.startsWith("{")||raw.startsWith("&&&START&&&"))json(raw) else json(String(rc4(key,decode(raw)),Charsets.UTF_8))}catch(_:Exception){throw LoginError("Облако Xiaomi: не удалось разобрать ответ") }
        if(parsed.optInt("code",-1)!=0){
            val code=parsed.optInt("code",-1)
            throw LoginError(if(code==2||code==3)"Сессия Xiaomi истекла (код "+code+"). Войдите по QR повторно." else "Xiaomi отклонил запрос (код "+code+")")
        }
        return parsed.opt("result")?:JSONObject()
    }
    private fun api(region:String,path:String,data:JSONObject):JSONObject=apiResult(region,path,data) as? JSONObject ?: JSONObject()
    private fun useSession(s:Session){
        uid=s.uid;security=s.security;serviceToken=s.serviceToken
    }
    fun viomiMap(s:Session):ByteArray{
        useSession(s)
        val result=apiResult(s.region,"/v2/home/get_interim_file_url",JSONObject().put("obj_name",s.uid+"/"+s.did+"/0")) as? JSONObject
            ?:throw LoginError("Viomi: облако не вернуло адрес карты")
        val url=result.optString("url")
        if(url.isBlank())throw LoginError("Viomi: облако не вернуло адрес карты")
        return downloadMap(url)
    }
    // Signed object URLs contain their own authorization. Never forward account cookies.
    private fun downloadMap(address:String):ByteArray{
        val url=try{URL(address)}catch(_:Exception){throw LoginError("Некорректный адрес карты")}
        if(!trusted(url))throw LoginError("Неизвестный сервер хранения карты")
        val c=url.openConnection() as HttpsURLConnection
        c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=20000
        try{
            if(c.responseCode!=200)throw LoginError("Файл карты: HTTP "+c.responseCode)
            return c.inputStream.use{input->
                val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){checkActive();val n=input.read(buffer);if(n<0)break;if(out.size()+n>8*1024*1024)throw LoginError("Файл карты слишком большой");out.write(buffer,0,n)}
                out.toByteArray()
            }
        }finally{c.disconnect()}
    }
    private fun historyRows(result:Any):org.json.JSONArray{
        if(result is org.json.JSONArray)return result
        if(result is JSONObject){
            for(k in listOf("list","data","records","logs","items")){
                val rows=result.optJSONArray(k)
                if(rows!=null)return rows
            }
        }
        throw LoginError("История: неизвестный формат ответа")
    }
    fun deviceLog(s:Session):org.json.JSONArray{
        useSession(s)
        val now=System.currentTimeMillis()/1000
        val data=JSONObject().put("did",s.did).put("time_start",now-90L*86400).put("time_end",now).put("limit",50)
        return historyRows(apiResult(s.region,"/v2/user/get_user_device_log",data,true))
    }
    fun deviceHistory(s:Session,key:String,type:String,raw:Boolean=false):org.json.JSONArray{
        useSession(s)
        val now=System.currentTimeMillis()/1000
        val data=JSONObject().put("did",s.did).put("uid",s.uid).put("key",key).put("type",type)
            .put("time_start",now-90L*86400).put("time_end",now).put("limit",50)
        val path=if(raw)"/v2/user/get_device_data_raw" else "/user/get_user_device_data"
        return historyRows(apiResult(s.region,path,data,true))
    }
    fun genericGet(s:Session,props:org.json.JSONArray):org.json.JSONArray{
        useSession(s)
        return apiResult(s.region,"/miotspec/prop/get",JSONObject().put("params",props)) as? org.json.JSONArray
            ?:throw LoginError("Облако не вернуло свойства")
    }
    fun genericSet(s:Session,siid:Int,piid:Int,value:Any){
        useSession(s)
        val params=org.json.JSONArray().put(JSONObject().put("did",s.did).put("siid",siid).put("piid",piid).put("value",value))
        val rows=apiResult(s.region,"/miotspec/prop/set",JSONObject().put("params",params)) as? org.json.JSONArray
        val code=rows?.optJSONObject(0)?.optInt("code",-1)?:-1
        if(code!=0)throw LoginError("Облако: код "+code)
    }
    fun cloudStatus(s:Session):Pair<Int?,Int?>{
        useSession(s)
        val props=org.json.JSONArray().put(JSONObject().put("did",s.did).put("siid",2).put("piid",1))
            .put(JSONObject().put("did",s.did).put("siid",3).put("piid",1))
        val result=apiResult(s.region,"/miotspec/prop/get",JSONObject().put("params",props)) as? org.json.JSONArray
            ?:throw LoginError("Облако не вернуло свойства")
        var mode:Int?=null
        var battery:Int?=null
        val codes=mutableListOf<Int>()
        for(i in 0 until result.length()){
            val row=result.optJSONObject(i)?:continue
            val code=row.optInt("code",-1);codes.add(code)
            if(code!=0||!row.has("value"))continue
            when(row.optInt("siid")){
                2->if(row.optInt("piid")==1)mode=row.optInt("value",-1).takeIf{it>=0}
                3->if(row.optInt("piid")==1)battery=row.optInt("value",-1).takeIf{it in 0..100}
            }
        }
        if(mode==null&&battery==null)throw LoginError("Облако: свойства недоступны, коды "+codes.joinToString())
        return mode to battery
    }
    fun cloudAction(s:Session,siid:Int,aiid:Int){
        useSession(s)
        val result=apiResult(s.region,"/miotspec/action",JSONObject().put("params",JSONObject().put("did",s.did).put("siid",siid).put("aiid",aiid).put("in",org.json.JSONArray())))
        val row=result as? JSONObject ?: (result as? org.json.JSONArray)?.optJSONObject(0)
        if(row?.optInt("code",-1)!=0)throw LoginError("Облако: команда не подтверждена, код "+(row?.optInt("code",-1)?:-1))
    }
    fun fetch(showQr:(Bitmap)->Unit,progress:(String)->Unit,allDevices:Boolean=false):List<Device>{
        try{
            val params=linkedMapOf("_qrsize" to "480","qs" to "%3Fsid%3Dxiaomiio%26_json%3Dtrue",
                "callback" to "https://sts.api.io.mi.com/sts","_hasLogo" to "false","sid" to "xiaomiio","serviceParam" to "",
                "_locale" to "ru_RU","_dc" to System.currentTimeMillis().toString())
            val start=request("https://account.xiaomi.com/longPolling/loginUrl?"+form(params))
            if(start.code!=200)throw LoginError("Не удалось получить QR-код Xiaomi")
            val login=json(start.text())
            val imageUrl=login.optString("qr")
            val pollUrl=login.optString("lp")
            if(imageUrl.isBlank()||pollUrl.isBlank())throw LoginError("Xiaomi не предоставил QR-вход")
            val image=request(imageUrl)
            val bitmap=if(image.code==200)BitmapFactory.decodeByteArray(image.bytes,0,image.bytes.size) else null
            showQr(bitmap?:throw LoginError("Не удалось загрузить QR-код"))
            val deadline=android.os.SystemClock.elapsedRealtime()+login.optLong("timeout",180).coerceIn(30,300)*1000
            var authorized:JSONObject?=null
            while(android.os.SystemClock.elapsedRealtime()<deadline){
                checkActive()
                try{
                    val poll=request(pollUrl,timeout=10000)
                    if(poll.code==200){
                        val payload=json(poll.text())
                        if(payload.has("ssecurity")&&payload.has("location")&&payload.has("userId")){authorized=payload;break}
                    }
                }catch(_:SocketTimeoutException){}
                Thread.sleep(800)
            }
            val auth=authorized?:throw LoginError("Время действия QR-кода истекло")
            uid=auth.getString("userId");security=auth.getString("ssecurity")
            val sts=request(auth.getString("location"),headers=mapOf("Content-Type" to "application/x-www-form-urlencoded"))
            if(sts.code!=200)throw LoginError("Xiaomi не завершил авторизацию")
            serviceToken=cookies.cookieStore.cookies.firstOrNull{it.name=="serviceToken"&&it.value.isNotBlank()}?.value
                ?:throw LoginError("Xiaomi не выдал разрешение на просмотр устройств")
            val found=linkedMapOf<String,Device>()
            val reports=mutableListOf<String>()
            val regions=if(allDevices)listOf("ru","cn","de","sg","us","tw","in","i2") else listOf("ru","de","sg","cn","us","tw","in","i2")
            for(region in regions){
                checkActive()
                progress("Вход подтвержден. Поиск устройств: "+region.uppercase(java.util.Locale.ROOT))
                val homes=linkedSetOf<Pair<String,String>>()
                val seen=linkedMapOf<String,JSONObject>()
                var successful=0
                var failures=0
                fun query(path:String,data:JSONObject):JSONObject?{
                    return try{api(region,path,data).also{successful++}}
                    catch(_:Exception){checkActive();failures++;null}
                }
                fun collect(list:org.json.JSONArray?){
                    for(n in 0 until (list?.length()?:0)){
                        val item=list?.optJSONObject(n)?:continue
                        val did=item.optString("did")
                        if(did.isBlank())continue
                        val old=seen[did]
                        if(old==null||!old.optString("token").matches(Regex("[0-9a-fA-F]{32}")))seen[did]=item
                    }
                }
                val own=query("/v2/homeroom/gethome",JSONObject().put("fg",true).put("fetch_share",true).put("fetch_share_dev",true).put("limit",300).put("app_ver",7))?.optJSONArray("homelist")
                for(n in 0 until (own?.length()?:0)){
                    val home=own?.optJSONObject(n)?:continue
                    val id=home.optString("id")
                    if(id.toLongOrNull()!=null)homes.add(id to uid)
                }
                val shared=query("/v2/user/get_device_cnt",JSONObject().put("fetch_own",true).put("fetch_share",true))?.optJSONObject("share")?.optJSONArray("share_family")
                for(n in 0 until (shared?.length()?:0)){
                    val home=shared?.optJSONObject(n)?:continue
                    val id=home.optString("home_id");val owner=home.optString("home_owner")
                    if(id.toLongOrNull()!=null&&owner.toLongOrNull()!=null)homes.add(id to owner)
                }
                for((id,owner) in homes){
                    if(owner.toLongOrNull()==null)continue
                    collect(query("/v2/home/home_device_list",JSONObject().put("home_id",id.toLong()).put("home_owner",owner.toLong()).put("limit",200).put("get_split_device",true).put("support_smart_home",true))?.optJSONArray("device_info"))
                }
                if(allDevices||seen.values.none{it.optString("model")=="deerma.vacuum.a2404"&&it.optString("token").matches(Regex("[0-9a-fA-F]{32}"))}){
                    collect(query("/home/device_list",JSONObject().put("getVirtualModel",false).put("getHuamiDevices",0))?.optJSONArray("list"))
                }
                val matching=seen.values.filter{allDevices||it.optString("model")=="deerma.vacuum.a2404"}
                for(item in matching){
                    val token=item.optString("token")
                    val validToken=token.takeIf{it.matches(Regex("[0-9a-fA-F]{32}"))&&!it.all{ch->ch=='0'}&&!it.all{ch->ch=='f'||ch=='F'}}.orEmpty()
                    val did=item.optString("did")
                    if(did.isBlank())continue
                    found[region+":"+did]=Device(item.optString("name",item.optString("model","Устройство")),item.optString("localip").takeUnless{it=="null"}.orEmpty(),validToken,region,Session(uid,security,serviceToken,region,did),item.optString("model"),item.optString("type"))
                }
                val models=seen.values.map{it.optString("model")}.filter{it.startsWith("deerma.vacuum.")}.distinct().take(6)
                reports.add(region+": "+(if(successful==0)"ошибка API" else "домов "+homes.size+", устройств "+seen.size+", X70 "+matching.size+(if(matching.isNotEmpty()&&found.isEmpty())" (без токена)" else ""))+(if(failures>0&&successful>0)", ошибок "+failures else "")+(if(models.isNotEmpty())" ["+models.joinToString()+"]" else ""))
                diagnostics="ID аккаунта: ••••"+uid.takeLast(4)+"\n"+reports.joinToString("\n")
                if(!allDevices&&found.isNotEmpty())break
            }
            return found.values.toList()
        }finally{
            uid="";security="";serviceToken="";cookies.cookieStore.removeAll()
        }
    }
}
