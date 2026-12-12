// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit

class PanelMediaPicker : ComponentActivity() {
    private val gif get() = intent.getBooleanExtra("gif", false)
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val old = selected(this, gif)
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                getSharedPreferences("panel_media", MODE_PRIVATE).edit { putString(gif.toString(), uri.toString()) }
                if (old != null && old != uri && old != selected(this, !gif))
                    runCatching { contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                Toast.makeText(this, R.string.panel_media_ready, Toast.LENGTH_LONG).show()
            }.onFailure { Toast.makeText(this, R.string.panel_media_failed, Toast.LENGTH_SHORT).show() }
        }
        finish()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state == null) runCatching { picker.launch(arrayOf(if (gif) "image/gif" else "image/*")) }
            .onFailure { Toast.makeText(this, R.string.panel_media_failed, Toast.LENGTH_SHORT).show(); finish() }
    }

    companion object {
        fun selected(context: Context, gif: Boolean): Uri? =
            context.getSharedPreferences("panel_media", MODE_PRIVATE).getString(gif.toString(), null)?.let(Uri::parse)

        fun open(context: Context, gif: Boolean) = context.startActivity(Intent(context, PanelMediaPicker::class.java)
            .putExtra("gif", gif).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

