package dev.airtv.launcher

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.*
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

internal class TuyaStore(context:Context){
    private val prefs=context.getSharedPreferences("tuya_v1",Context.MODE_PRIVATE)
    private fun key():SecretKey{
        val alias="airtv.tuya.v1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())}.generateKey()
    }
    private fun saveEncrypted(name:String,j:JSONObject){
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key())
        check(c.iv.size==12)
        check(prefs.edit().putString(name,Base64.encodeToString(c.iv+c.doFinal(j.toString().toByteArray()),Base64.NO_WRAP)).commit())
    }
    private fun readEncrypted(name:String):JSONObject? { return try{
        val bytes=Base64.decode(prefs.getString(name,null)?:return null,Base64.DEFAULT)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        JSONObject(String(c.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
    }catch(_:Exception){null} }
    fun save(j:JSONObject)=saveEncrypted("session",j)
    fun session():JSONObject?=readEncrypted("session")
    fun rememberCode(code:String)=saveEncrypted("user_code",JSONObject().put("code",code))
    fun rememberedCode():String?=readEncrypted("user_code")?.optString("code")?.takeIf{it.matches(Regex("[A-Za-z0-9_-]{4,80}"))}
    fun devices():JSONArray=try{JSONArray(prefs.getString("devices","[]"))}catch(_:Exception){JSONArray()}
    fun saveDevices(rows:JSONArray){
        val safe=JSONArray()
        for(i in 0 until rows.length()){val d=rows.optJSONObject(i)?:continue;safe.put(JSONObject().put("id",d.optString("id")).put("name",d.optString("name")).put("category",d.optString("category")))}
        prefs.edit().putString("devices",safe.toString()).apply()
    }
    fun clear(){prefs.edit().clear().commit()}
}

/** Device sharing protocol adapted from Tuya Device Sharing SDK (MIT). */
internal class TuyaClient(private val store:TuyaStore){
    class Failure(message:String):Exception(message)
    companion object{const val CLIENT="HA_3y9q4ak7g4ephrvke";const val SCHEMA="haauthorize"}
    private var auth=store.session()
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun hex(b:ByteArray)=b.joinToString(""){String.format(java.util.Locale.ROOT,"%02x",it.toInt() and 255)}
    private fun hmac(key:String,data:String)=Mac.getInstance("HmacSHA256").apply{init(SecretKeySpec(key.toByteArray(),"HmacSHA256"))}.doFinal(data.toByteArray())
    private fun b64(b:ByteArray)=Base64.encodeToString(b,Base64.NO_WRAP)
    private fun crypt(s:String,key:String):String{
        val alphabet="ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
        val rand=SecureRandom();val nonce=(1..12).map{alphabet[rand.nextInt(alphabet.length)]}.joinToString("").toByteArray()
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,SecretKeySpec(key.toByteArray(),"AES"),GCMParameterSpec(128,nonce))
        return b64(nonce)+b64(c.doFinal(s.toByteArray()))
    }
    private fun decrypt(s:String,key:String):Any{
        val b=Base64.decode(s,Base64.DEFAULT);require(b.size>=28)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,SecretKeySpec(key.toByteArray(),"AES"),GCMParameterSpec(128,b.copyOfRange(0,12)))
        return JSONTokener(String(c.doFinal(b.copyOfRange(12,b.size)),Charsets.UTF_8)).nextValue()
    }
    private fun request(url:String,method:String,headers:Map<String,String> = emptyMap(),body:String?=null,stage:String="Облачный запрос"):JSONObject{
        val u=URL(url);val h=u.host.lowercase(java.util.Locale.ROOT)
        require(u.protocol=="https"&&u.userInfo==null&&(u.port==-1||u.port==443)&&listOf("iotbing.com","tuya.com","tuyacn.com","tuyaeu.com","tuyaus.com","tuyain.com").any{h==it||h.endsWith("."+it)})
        val c=u.openConnection() as HttpsURLConnection
        c.instanceFollowRedirects=false;c.connectTimeout=15000;c.readTimeout=60000;c.requestMethod=method
        try{
            for((k,v) in headers)c.setRequestProperty(k,v)
            if(method=="POST"){val b=body?.toByteArray()?:ByteArray(0);c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(b.size);c.outputStream.use{it.write(b)}}
            if(c.responseCode !in 200..299)throw Failure("Smart Life: HTTP "+c.responseCode)
            return c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;if(out.size()+n>4*1024*1024)throw Failure("Ответ слишком большой");out.write(b,0,n)};JSONObject(out.toString("UTF-8"))}
        }catch(e:java.net.SocketTimeoutException){throw Failure(stage+": сервер "+h+" не ответил вовремя")}
        catch(e:java.net.UnknownHostException){throw Failure(stage+": DNS не разрешил "+h)}
        catch(e:java.net.ConnectException){throw Failure(stage+": нет соединения с "+h)}
        finally{c.disconnect()}
    }
    fun qr(code:String):String{
        val r=request("https://apigw.iotbing.com/v1.0/m/life/home-assistant/qrcode/tokens?clientid="+enc(CLIENT)+"&usercode="+enc(code)+"&schema="+SCHEMA,"POST",stage="Получение QR")
        if(!r.optBoolean("success"))throw Failure("QR: код "+r.optInt("code"))
        val t=r.optJSONObject("result")?.optString("qrcode").orEmpty()
        if(t.isBlank())throw Failure("QR не получен")
        return t
    }
    fun poll(code:String,token:String):JSONObject?{
        val r=request("https://apigw.iotbing.com/v1.0/m/life/home-assistant/qrcode/tokens/"+enc(token)+"?clientid="+enc(CLIENT)+"&usercode="+enc(code),"GET",stage="Подтверждение QR")
        if(!r.optBoolean("success"))return null
        val j=r.getJSONObject("result").put("t",r.optLong("t",System.currentTimeMillis()))
        require(j.optString("access_token").isNotBlank()&&j.optString("refresh_token").isNotBlank()&&j.optString("endpoint").startsWith("https://"))
        return j
    }
    fun accept(j:JSONObject){auth=j;store.save(j)}
    private fun api(path:String,params:JSONObject?=null,body:JSONObject?=null,refresh:Boolean=true):Any{
        var a=auth?:throw Failure("Войдите в Smart Life")
        if(refresh&&a.optLong("t")+a.optLong("expire_time")*1000L<System.currentTimeMillis()+60000){
            val result=api("/v1.0/m/token/"+enc(a.getString("refresh_token")),refresh=false) as? JSONObject?:throw Failure("Обновите вход")
            a=JSONObject(a.toString()).put("t",System.currentTimeMillis()).put("expire_time",result.getLong("expireTime")).put("access_token",result.getString("accessToken")).put("refresh_token",result.getString("refreshToken"))
            accept(a)
        }
        val rid=UUID.randomUUID().toString()
        val hash=hex(MessageDigest.getInstance("MD5").digest((rid+a.getString("refresh_token")).toByteArray()))
        val key=hex(hmac(rid,hash)).take(16)
        val query=params?.let{crypt(it.toString(),key)}.orEmpty()
        val payload=body?.let{crypt(it.toString(),key)}.orEmpty()
        val headers=linkedMapOf("X-appKey" to CLIENT,"X-requestId" to rid,"X-sid" to "","X-time" to System.currentTimeMillis().toString(),"X-token" to a.getString("access_token"))
        headers["X-sign"]=hex(hmac(hash,headers.entries.filter{it.value.isNotEmpty()}.joinToString("||"){it.key+"="+it.value}+query+payload))
        val response=request(a.getString("endpoint").trimEnd('/')+path+(if(query.isEmpty())"" else "?encdata="+enc(query)),if(body==null)"GET" else "POST",headers,if(body==null)null else JSONObject().put("encdata",payload).toString())
        if(!response.optBoolean("success"))throw Failure("Smart Life: код "+response.optInt("code"))
        val result=response.opt("result")
        return if(result is String&&result.isNotBlank())decrypt(result,key) else result?:JSONObject.NULL
    }
    fun homes()=api("/v1.0/m/life/users/homes") as? JSONArray?:throw Failure("Нет списка домов")
    fun devices():JSONArray{
        val homes=homes();val found=linkedMapOf<String,JSONObject>()
        for(i in 0 until homes.length()){val h=homes.getJSONObject(i);val rows=api("/v1.0/m/life/ha/home/devices",JSONObject().put("homeId",h.getString("ownerId"))) as? JSONArray?:continue
            for(n in 0 until rows.length()){val d=rows.getJSONObject(n);if(d.optString("id").isNotBlank())found[d.getString("id")]=d}}
        return JSONArray(found.values.toList()).also{store.saveDevices(it)}
    }
    fun detail(id:String):JSONObject{
        val a=api("/v1.0/m/life/ha/devices/detail",JSONObject().put("devIds",id)) as? JSONArray?:throw Failure("Нет данных")
        return (0 until a.length()).mapNotNull{a.optJSONObject(it)}.firstOrNull{it.optString("id")==id}?:throw Failure("Устройство не найдено")
    }
    fun spec(id:String)=api("/v1.1/m/life/"+enc(id)+"/specifications") as? JSONObject?:throw Failure("Нет спецификации")
    fun send(id:String,code:String,value:Any){val r=api("/v1.1/m/thing/"+enc(id)+"/commands",body=JSONObject().put("commands",JSONArray().put(JSONObject().put("code",code).put("value",value))));if(r==false)throw Failure("Команда отклонена")}
    fun scenes():JSONArray{
        val homes=homes();val out=JSONArray()
        for(i in 0 until homes.length()){val id=homes.getJSONObject(i).getString("ownerId");val rows=api("/v1.0/m/scene/ha/home/scenes",JSONObject().put("homeId",id)) as? JSONArray?:continue
            for(n in 0 until rows.length()){val j=rows.getJSONObject(n);if(j.optBoolean("enabled",true))out.put(j.put("homeId",id))}}
        return out
    }
    fun trigger(home:String,id:String){val r=api("/v1.0/m/scene/ha/trigger",body=JSONObject().put("homeId",home).put("sceneId",id));if(r==false)throw Failure("Сценарий отклонен")}
}
