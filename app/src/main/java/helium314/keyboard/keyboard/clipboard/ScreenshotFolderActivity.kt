// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

class ScreenshotFolderActivity : ComponentActivity() {
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) saveFolder(tree)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val initial = prefs().getString(FOLDER, null)?.let(Uri::parse)
            ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Pictures/Screenshots")
        try {
            picker.launch(initial)
        } catch (_: ActivityNotFoundException) {
            showError()
            finish()
        }
    }

    private fun saveFolder(tree: Uri) {
        val previous = prefs().getString(FOLDER, null)
        try {
            contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs().edit().putString(FOLDER, tree.toString()).apply()
        } catch (_: SecurityException) {
            showError()
            return
        }
        if (previous != null && previous != tree.toString()) {
            try {
                contentResolver.releasePersistableUriPermission(Uri.parse(previous), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { /* The previous grant was already revoked. */ }
        }
    }

    private fun showError() = Toast.makeText(this, R.string.clipboard_screenshot_folder_error, Toast.LENGTH_SHORT).show()

    companion object {
        internal const val FOLDER = "clipboard_screenshot_folder"
    }
}
