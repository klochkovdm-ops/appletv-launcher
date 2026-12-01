package dev.airtv.launcher

import java.net.DatagramSocket
import java.net.DatagramPacket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.json.JSONArray
import kotlin.random.Random

/** Local MiIO transport. No credentials in logs, no cloud, no command retries. */
internal class VacuumClient(private val host:String, hex:String, private val expectedDid:Long?=null){
    private val token=hex.chunked(2).map{it.toInt(16).toByte()}.toByteArray()
    private fun md5(data:ByteArray)=MessageDigest.getInstance("MD5").digest(data)
    private val aesKey=md5(token)
    private val aesIv=md5(aesKey+token)
    private fun crypt(mode:Int,bytes:ByteArray):ByteArray{
        // Avoid Cipher.iv shadowing the MiIO IV inside a Kotlin apply receiver.
        // Cipher.getIV() is null before init(), which caused NullPointerException.
        val cipher=Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(mode,SecretKeySpec(aesKey,"AES"),IvParameterSpec(aesIv))
        return cipher.doFinal(bytes)
    }
    class ExchangeError(message:String):Exception(message)
    private fun rpc(method:String,params:Any):Any{
        var stage="создание UDP-сокета"
        try{
        val address=InetAddress.getByName(host)
        DatagramSocket().use{sock->
            sock.soTimeout=3500
            fun send(bytes:ByteArray){sock.send(DatagramPacket(bytes,bytes.size,address,54321))}
            fun receive():ByteArray{
                val deadline=android.os.SystemClock.elapsedRealtime()+3500
                while(true){
                    val left=deadline-android.os.SystemClock.elapsedRealtime()
                    if(left<=0)throw java.net.SocketTimeoutException()
                    sock.soTimeout=left.toInt()
                    val buffer=ByteArray(8192)
                    val packet=DatagramPacket(buffer,buffer.size)
                    sock.receive(packet)
                    if(packet.address==address&&packet.port==54321)return buffer.copyOf(packet.length)
                }
            }
            stage="обнаружение устройства"
            val hello=ByteArray(32){0xff.toByte()}
            ByteBuffer.wrap(hello).putShort(0x2131.toShort()).putShort(32.toShort())
            send(hello)
            val h=try{receive()}catch(_:java.net.SocketTimeoutException){error("MiIO: нет ответа на обнаружение (UDP 54321)")}
            require(h.size>=32 && ByteBuffer.wrap(h).getShort().toInt()==0x2131){"Некорректный ответ устройства"}
            stage="подготовка зашифрованного запроса"
            val did=ByteBuffer.wrap(h).getInt(8)
            if(expectedDid!=null && (did.toLong() and 0xffffffffL)!=expectedDid)error("MiIO: IP принадлежит другому устройству")
            val stamp=ByteBuffer.wrap(h).getInt(12)
            val id=Random.nextInt(1,10000)
            val json=JSONObject().put("id",id).put("method",method).put("params",params)
            val payload=crypt(Cipher.ENCRYPT_MODE,(json.toString()+"\u0000").toByteArray(Charsets.UTF_8))
            val msg=ByteBuffer.allocate(32+payload.size).putShort(0x2131.toShort()).putShort((32+payload.size).toShort())
                .putInt(0).putInt(did).putInt(stamp).put(token).put(payload).array()
            md5(msg).copyInto(msg,16)
            stage="отправка MIoT-запроса"
            send(msg)
            stage="ожидание ответа"
            val reply=try{receive()}catch(_:java.net.SocketTimeoutException){error("MiIO: обнаружен, но нет ответа на зашифрованный запрос")}
            require(reply.size>32 && ByteBuffer.wrap(reply).getShort().toInt()==0x2131 &&
                (ByteBuffer.wrap(reply).getShort(2).toInt() and 0xffff)==reply.size &&
                ByteBuffer.wrap(reply).getInt(8)==did){"Некорректный ответ устройства"}
            stage="проверка токена и контрольной суммы"
            val expected=reply.copyOfRange(16,32)
            val check=reply.copyOf()
            token.copyInto(check,16)
            require(MessageDigest.isEqual(expected,md5(check))){"Токен не подходит"}
            stage="расшифровка ответа"
            val response=JSONObject(String(crypt(Cipher.DECRYPT_MODE,reply.copyOfRange(32,reply.size)),Charsets.UTF_8).trimEnd('\u0000'))
            require(response.optInt("id",-1)==id){"Ответ не соответствует запросу"}
            if(response.has("error"))error("MiIO: код ошибки "+(response.optJSONObject("error")?.optInt("code",-1)?:-1))
            stage="разбор результата"
            return response.opt("result")?.takeUnless{it==JSONObject.NULL}?:error("MiIO: ответ не содержит result")
        }
        }catch(e:Exception){
            val frame=e.stackTrace.firstOrNull{it.className.startsWith("dev.airtv.launcher.")}
            val location=frame?.let{it.methodName+":"+it.lineNumber}.orEmpty()
            val safe=e.message?.takeIf{it.startsWith("MiIO:")||it in listOf("Токен не подходит","Некорректный ответ устройства","Ответ не соответствует запросу")}
            val detail=safe?:e.javaClass.simpleName
            val report="MiIO: "+stage+" · "+detail+" · "+location
            android.util.Log.w("AirTVVacuum",report)
            throw ExchangeError(report)
        }
    }
    fun genericGet(props:JSONArray):JSONArray=rpc("get_properties",props) as? JSONArray ?: error("MIoT: нет списка свойств")
    fun genericSet(siid:Int,piid:Int,value:Any){
        val params=JSONArray().put(JSONObject().put("did","$siid-$piid").put("siid",siid).put("piid",piid).put("value",value))
        val rows=rpc("set_properties",params) as? JSONArray
        val code=rows?.optJSONObject(0)?.optInt("code",-1)?:-1
        check(code==0){"MiIO: код "+code}
    }
    fun status():Pair<Int?,Int?>{
        val props=JSONArray().put(JSONObject().put("did","status").put("siid",2).put("piid",1))
            .put(JSONObject().put("did","battery").put("siid",3).put("piid",1))
        val result=rpc("get_properties",props) as? JSONArray ?: error("MIoT недоступен")
        var state:Int?=null
        var battery:Int?=null
        for(i in 0 until result.length()){
            val row=result.optJSONObject(i)?:continue
            if(row.optInt("code",-1)!=0 || !row.has("value"))continue
            when(row.optInt("siid",if(row.optString("did")=="status")2 else if(row.optString("did")=="battery")3 else -1)){
                2->state=row.optInt("value",-1).takeIf{it>=0}
                3->battery=row.optInt("value",-1).takeIf{it in 0..100}
            }
        }
        check(state!=null || battery!=null){"MiIO: свойства не получены, коды "+(0 until result.length()).joinToString{result.optJSONObject(it)?.optInt("code",-1).toString()}}
        return state to battery
    }
    fun action(siid:Int,aiid:Int){
        val result=rpc("action",JSONObject().put("did","call-$siid-$aiid").put("siid",siid).put("aiid",aiid).put("in",JSONArray()))
        val obj=result as? JSONObject ?: (result as? JSONArray)?.optJSONObject(0)
        check(obj?.optInt("code",-1)==0){"Команда не подтверждена пылесосом"}
    }
}
