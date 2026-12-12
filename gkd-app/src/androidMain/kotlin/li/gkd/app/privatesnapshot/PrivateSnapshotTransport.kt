package li.gkd.app.privatesnapshot

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal class PrivateSnapshotTransport(context: Context) {
    private val prefs = context.getSharedPreferences("private_snapshot_pairing",Context.MODE_PRIVATE)
    private val alias = "autoandroid.private.snapshot.pairing.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun credentials(): JSONObject {
        val existing = prefs.getString("sealed",null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (existing != null) {
            val bytes = Base64.decode(existing,Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            return JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
        }
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it.toInt() and 255) }
        val data = JSONObject().put("deviceId",UUID.randomUUID().toString()).put("secret",secret)
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(cipher.iv.size == 12)
        val encoded = Base64.encodeToString(cipher.iv+cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs.edit().putString("sealed",encoded).commit())
        return data
    }
    fun request(action: String, payload: JSONObject? = null): JSONObject {
        require(action in setOf("pair","status","upload","delete"))
        val body = credentials()
        if (action=="upload") body.put("snapshot",requireNotNull(payload))
        if (action=="delete") body.put("snapshotId",requireNotNull(payload).getString("snapshotId"))
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= PrivateSnapshotStorage.MAX_BYTES)
        val c = URL("https://autoandroid-snapshots.christorng.idv.tw/api/"+action).openConnection() as HttpsURLConnection
        try {
            c.instanceFollowRedirects=false
            c.useCaches=false
            c.connectTimeout=15000
            c.readTimeout=20000
            c.requestMethod="POST"
            c.doOutput=true
            c.setRequestProperty("Content-Type","application/json")
            c.setRequestProperty("Cache-Control","no-store")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            if (c.responseCode != 200) error("Request rejected (HTTP "+c.responseCode+")")
            return c.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(4096)
                while(true){ val n=input.read(buffer); if(n<0)break; check(out.size()+n<=65536); out.write(buffer,0,n) }
                JSONObject(out.toString("UTF-8"))
            }
        } finally { c.disconnect() }
    }
}
