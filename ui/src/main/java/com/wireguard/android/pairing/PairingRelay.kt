package com.wireguard.android.pairing

import com.wireguard.android.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

class PairingRelay {
    val session=PairingCrypto.randomId()
    private val owner=PairingCrypto.randomId()
    private val base=BuildConfig.PAIRING_RELAY_URL.also {
        val u=URI(it)
        require(u.scheme=="https" && !u.host.isNullOrEmpty() && u.rawUserInfo==null && u.rawQuery==null && u.rawFragment==null && u.path.isNullOrEmpty())
    }
    class Failure(val status: Int): IOException("Pairing request failed")
    fun url(pk: String)="$base/pair/$session#pk=$pk"
    fun create() { request("PUT") }
    fun poll()=request("GET","/message")
    fun confirm() { request("POST","/confirm") }
    fun result(code: String) { request("POST","/result",JSONObject().put("status",code)) }
    fun cancel() { request("DELETE") }
    private fun request(method: String,path: String="",body: JSONObject?=null): JSONObject {
        val c=(URL("$base/api/$session$path").openConnection() as HttpURLConnection).apply {
            requestMethod=method;connectTimeout=8000;readTimeout=8000;instanceFollowRedirects=false;useCaches=false
            setRequestProperty("Authorization","Bearer $owner");setRequestProperty("Accept","application/json")
            setRequestProperty("User-Agent","WGKeyTest-TV/3.5")
        }
        try {
            if(body!=null) {c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use {it.write(body.toString().toByteArray(Charsets.UTF_8))}}
            if(c.responseCode !in 200..299) throw Failure(c.responseCode)
            val bytes=c.inputStream.use {stream ->
                val out=ByteArrayOutputStream(); val b=ByteArray(4096)
                while(true) {val n=stream.read(b);if(n<0)break;if(out.size()+n>48000)throw Failure(502);out.write(b,0,n)}
                out.toByteArray()
            }
            return JSONObject(String(bytes,Charsets.UTF_8))
        } finally {c.disconnect()}
    }
}
