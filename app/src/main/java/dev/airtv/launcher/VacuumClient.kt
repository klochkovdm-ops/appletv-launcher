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
internal class VacuumClient(private val host:String, hex:String){
    private val token=hex.chunked(2).map{it.toInt(16).toByte()}.toByteArray()
    private fun md5(data:ByteArray)=MessageDigest.getInstance("MD5").digest(data)
    private val key=md5(token)
    private val iv=md5(key+token)
    private fun crypt(mode:Int,bytes:ByteArray):ByteArray=
        Cipher.getInstance("AES/CBC/PKCS5Padding").apply{
            init(mode,SecretKeySpec(key,"AES"),IvParameterSpec(iv))
        }.doFinal(bytes)
    private fun rpc(method:String,params:Any):Any{
        val address=InetAddress.getByName(host)
        DatagramSocket().use{sock->
            sock.connect(address,54321)
            sock.soTimeout=3500
            fun send(bytes:ByteArray){sock.send(DatagramPacket(bytes,bytes.size,address,54321))}
            fun receive():ByteArray{
                val packet=DatagramPacket(ByteArray(8192),8192)
                sock.receive(packet)
                return packet.data.copyOf(packet.length)
            }
            val hello=ByteArray(32){0xff.toByte()}
            ByteBuffer.wrap(hello).putShort(0x2131.toShort()).putShort(32.toShort())
            send(hello)
            val h=try{receive()}catch(_:java.net.SocketTimeoutException){error("MiIO: нет ответа на обнаружение (UDP 54321)")}
            require(h.size>=32 && ByteBuffer.wrap(h).getShort().toInt()==0x2131){"Некорректный ответ устройства"}
            val did=ByteBuffer.wrap(h).getInt(8)
            val stamp=ByteBuffer.wrap(h).getInt(12)
            val id=Random.nextInt(1,10000)
            val json=JSONObject().put("id",id).put("method",method).put("params",params)
            val payload=crypt(Cipher.ENCRYPT_MODE,(json.toString()+"\u0000").toByteArray(Charsets.UTF_8))
            val msg=ByteBuffer.allocate(32+payload.size).putShort(0x2131.toShort()).putShort((32+payload.size).toShort())
                .putInt(0).putInt(did).putInt(stamp).put(token).put(payload).array()
            md5(msg).copyInto(msg,16)
            send(msg)
            val reply=try{receive()}catch(_:java.net.SocketTimeoutException){error("MiIO: обнаружен, но нет ответа на зашифрованный запрос")}
            require(reply.size>32 && ByteBuffer.wrap(reply).getShort().toInt()==0x2131 &&
                (ByteBuffer.wrap(reply).getShort(2).toInt() and 0xffff)==reply.size &&
                ByteBuffer.wrap(reply).getInt(8)==did){"Некорректный ответ устройства"}
            val expected=reply.copyOfRange(16,32)
            val check=reply.copyOf()
            token.copyInto(check,16)
            require(MessageDigest.isEqual(expected,md5(check))){"Токен не подходит"}
            val response=JSONObject(String(crypt(Cipher.DECRYPT_MODE,reply.copyOfRange(32,reply.size)),Charsets.UTF_8).trimEnd('\u0000'))
            require(response.optInt("id",-1)==id){"Ответ не соответствует запросу"}
            if(response.has("error"))error("MiIO: код ошибки "+(response.optJSONObject("error")?.optInt("code",-1)?:-1))
            return response.get("result")
        }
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
