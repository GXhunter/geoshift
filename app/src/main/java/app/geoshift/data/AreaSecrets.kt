package app.geoshift.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Each file's presence represents opt-in for one service. Never included in settings exports. */
internal class AreaSecrets(private val dir: File, private val alias: String = "geoshift.area.v1") {
    private fun file(wifi: Boolean) = AtomicFile(File(dir, if (wifi) "wigle.enc" else "opencellid.enc"))

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    fun save(wifi: Boolean, name: String, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(byteArrayOf(if (wifi) 1 else 0))
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { it.writeUTF(name); it.writeUTF(token) }
        val encrypted = cipher.doFinal(bytes.toByteArray())
        val file = file(wifi)
        val out = file.startWrite()
        try {
            out.write(cipher.iv)
            out.write(encrypted)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun read(wifi: Boolean): Pair<String, String>? {
        val file = file(wifi)
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(byteArrayOf(if (wifi) 1 else 0))
        return DataInputStream(cipher.doFinal(bytes, 12, bytes.size - 12).inputStream()).use {
            it.readUTF() to it.readUTF()
        }
    }

    fun delete(wifi: Boolean) {
        val file = file(wifi)
        file.delete()
        check(!file.baseFile.exists())
    }
}
