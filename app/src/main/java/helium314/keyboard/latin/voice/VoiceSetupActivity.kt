// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.utils.Theme
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.AtomicFile
import android.view.WindowManager
import android.widget.Toast
import helium314.keyboard.latin.R
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

internal object VoiceKey {
    private const val ALIAS = "deepseek-dictation"
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, ALIAS))
    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun read(context: Context): String {
        val bytes = try { file(context).readFully() } catch (_: FileNotFoundException) { return "" }
        if (Build.VERSION.SDK_INT < 23) return bytes.toString(Charsets.UTF_8)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)
        }
    }

    fun save(context: Context, key: String) {
        val target = file(context)
        if (key.isEmpty()) { target.delete(); return }
        val raw = key.toByteArray()
        val bytes = if (Build.VERSION.SDK_INT < 23) raw else Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, secret())
            iv + doFinal(raw)
        }
        val stream = target.startWrite()
        try { stream.write(bytes); target.finishWrite(stream) }
        catch (e: Exception) { target.failWrite(stream); throw e }
    }
}

class VoiceSetupActivity : ComponentActivity() {
    companion object {
        const val SETTING = "deepseek_asr_settings"
        fun open(context: Context) = context.startActivity(Intent(context, VoiceSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) Toast.makeText(this, R.string.asr_need_mic, Toast.LENGTH_LONG).show()
            finish()
        }
        setContent {
            Theme {
                Surface(Modifier.fillMaxSize()) {
                    var key by remember { mutableStateOf("") }
                    var error by remember { mutableIntStateOf(0) }
                    Column(Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.asr_settings), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.asr_disclosure))
                        OutlinedTextField(key, { key = it; error = 0 }, modifier = Modifier.fillMaxWidth(),
                            label = { Text("DeepSeek API Key") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(), isError = error != 0)
                        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = {
                                val entered = key.trim()
                                try {
                                    when {
                                        entered.isEmpty() && VoiceKey.read(this@VoiceSetupActivity).isEmpty() ->
                                            error = R.string.asr_missing_key
                                        entered.any { it.code !in 33..126 } -> error = R.string.asr_invalid_key
                                        else -> {
                                            if (entered.isNotEmpty()) VoiceKey.save(this@VoiceSetupActivity, entered)
                                            key = ""
                                            if (ContextCompat.checkSelfPermission(this@VoiceSetupActivity,
                                                    Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                                                finish()
                                            else permission.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                } catch (_: Exception) { error = R.string.asr_key_error }
                            }) { Text(stringResource(android.R.string.ok)) }
                            TextButton(onClick = { VoiceKey.save(this@VoiceSetupActivity, ""); finish() }) {
                                Text(stringResource(R.string.asr_remove))
                            }
                        }
                    }
                }
            }
        }
    }
}
