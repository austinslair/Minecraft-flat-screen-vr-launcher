package dev.voxyquest.bridge

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.TextView

/** User-granted document access; no broad storage permission is required. */
class ModImportActivity : Activity() {
    private val world get() = intent.getBooleanExtra("world", false)
    private val logo get() = intent.getBooleanExtra("logo", false)
    private val cover get() = intent.getBooleanExtra("cover", false)
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { text = if (world) "Choose a Java world ZIP…" else if (logo) "Choose a launcher logo…" else if (cover) "Choose an instance image…" else "Choose a mod or modpack…"; textSize = 22f }
        setContentView(status)
        if (savedInstanceState == null) {
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (cover || logo) "image/*" else "*/*"
                }, 1)
            } catch (_: Exception) { showResult("No file picker is available on this device.") }
        }
    }

    @Deprecated("Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        val instance = intent.getStringExtra("instance_name") ?: run { finish(); return }
        if (world) {
            status.text = "Importing world into $instance…"
            Thread({
                val message = runCatching {
                    require(uri.scheme == "content" && !MinecraftGameActivity.isRunning)
                    val dir = requireNotNull(InstanceCover.forName(instance)?.parentFile)
                    val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Imported world"
                    val saved = requireNotNull(contentResolver.openInputStream(uri)).use {
                        WorldImport.install(it, dir, name.substringBeforeLast('.'))
                    }
                    "Saved as $saved in $instance. Open Singleplayer to play."
                }.getOrElse { "Import failed. " + (it.message ?: "Choose one Java world ZIP.") }
                runOnUiThread { if (!isFinishing && !isDestroyed) showResult(message) }
            }, "VoxyQuest-World").start()
            return
        }
        if (cover || logo) {
            status.text = "Saving image…"
            Thread({
                val saved = runCatching { InstanceCover.importImage(this, instance, uri, logo) }.isSuccess
                runOnUiThread {
                    if (saved) finish() else showResult("Could not read this image. Try a smaller JPEG or PNG.")
                }
            }, "VoxyQuest-Cover").start()
            return
        }
        Thread({
            val message = runCatching {
                var filename = ""
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) filename = it.getString(0)
                }
                contentResolver.openInputStream(uri)?.use {
                    if (filename.endsWith(".mrpack", true)) {
                        LauncherOperations.importModpack(this, it) { step -> runOnUiThread { status.text = step } }
                    } else {
                        val added = LauncherOperations.importMod(instance, filename, it)
                        if (!added.startsWith("Added ")) added else {
                            runOnUiThread { status.text = "Checking what this mod needs…" }
                            added + LauncherOperations.installMissingDependencies(instance)
                        }
                    }
                } ?: "Could not open that file."
            }.getOrDefault("Could not import the file. Check the file and free space.")
            runOnUiThread { showResult(message) }
        }, "VoxyQuest-ModImport").start()
    }

    private fun showResult(message: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this).setTitle(if (world) "Import world" else if (logo) "Launcher logo" else if (cover) "Instance image" else if (message.contains("modpack")) "Add modpack" else "Add mod").setMessage(message)
            .setCancelable(false).setPositiveButton("Done") { _, _ -> finish() }.show()
    }
}
