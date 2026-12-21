package dev.voxyquest.bridge

import android.app.AlertDialog
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.provider.Settings
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import pojlib.util.Constants
import pojlib.util.GsonUtils
import pojlib.util.Logger
import pojlib.util.Renderer
import pojlib.util.json.MinecraftInstances
import org.godotengine.godot.Godot
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.UsedByGodot
import org.lwjgl.glfw.CallbackBridge
import pojlib.PojlibRuntime
import pojlib.install.VoxyQuestInstaller
import pojlib.account.LoginHelper

class VoxyQuestBridgePlugin(godot: Godot) : GodotPlugin(godot) {
    private var accountRestoreRequested = false
    private var previousLaunchReportShown = false
    private var updateCheckRequested = false

    companion object {
        private const val MICROSOFT_DEVICE_LOGIN_FALLBACK = "https://microsoft.com/devicelogin"
        private const val MICROPHONE_PERMISSION_REQUEST = 2471
        private const val PREFERENCES = "voxyquest_launcher"
        private const val KEY_RENDERER = "renderer"
    }

    override fun getPluginName(): String = BuildConfig.GODOT_PLUGIN_NAME

    @UsedByGodot
    fun getBridgeVersion(): String = "0.6.0"

    @UsedByGodot
    fun getHostEngine(): String = "Godot"

    @UsedByGodot
    fun isAndroidRuntimeReady(): Boolean = activity != null

    @UsedByGodot
    fun hasVoxyPreview(): Boolean {
        val host = activity ?: return false
        return runCatching { host.assets.open("voxyclient/bootstrap.jar").close() }.isSuccess
    }

    @UsedByGodot
    fun openVoxyPreview(): Boolean {
        val host = activity ?: return false
        if (!hasVoxyPreview()) return false
        return runCatching {
            host.startActivity(android.content.Intent().setClassName(host, "dev.voxyquest.runtime.ClientActivity"))
        }.isSuccess
    }

    @UsedByGodot
    fun initializePojlib(): Boolean {
        val hostActivity = activity ?: return false
        return runCatching {
            PojlibRuntime.initialize(hostActivity)
            // Creating the logger rotates the previous process's latestlog.txt into
            // previouslog.txt. This lets us recover the final launch breadcrumbs even
            // when Android/native code killed the process without a Java exception.
            Logger.getInstance()
            maybeShowPreviousLaunchReport(hostActivity)
            if (!updateCheckRequested) {
                updateCheckRequested = true
                LauncherUpdater.checkOnStart(hostActivity)
            }
            if (!accountRestoreRequested && BuildConfig.MICROSOFT_CLIENT_ID.isNotBlank()) {
                accountRestoreRequested = LoginHelper.restoreSession(
                    hostActivity,
                    BuildConfig.MICROSOFT_CLIENT_ID,
                )
            }
            PojlibRuntime.isInitialized()
        }.getOrDefault(false)
    }

    private fun maybeShowPreviousLaunchReport(hostActivity: android.app.Activity) {
        if (previousLaunchReportShown) return
        previousLaunchReportShown = true

        val previous = File(Constants.USER_HOME, "previouslog.txt")
        if (!previous.isFile || previous.length() <= 0L) return
        val prefs = hostActivity.getSharedPreferences("launch_reports", Context.MODE_PRIVATE)
        val stamp = "${previous.lastModified()}-${previous.length()}"
        if (prefs.getString("seen", null) == stamp) return
        val usefulLines = runCatching { LaunchReview.review(previous) }.getOrNull() ?: return

        val details = if (usefulLines.isEmpty()) {
            "The previous Minecraft process ended before it could write a normal exit or Java exception."
        } else {
            usefulLines.joinToString("\n")
        }
        val report = "The previous Minecraft launch ended unexpectedly. Copy this report and send it back so the exact crash stage can be fixed.\n\n$details"

        hostActivity.runOnUiThread {
            if (hostActivity.isFinishing || hostActivity.isDestroyed) return@runOnUiThread
            AlertDialog.Builder(hostActivity)
                .setTitle("Previous Minecraft crash")
                .setMessage(report)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy report") { _, _ ->
                    val clipboard = hostActivity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("VoxyQuest crash report", report))
                }
                .show()
            prefs.edit().putString("seen", stamp).apply()
        }
    }

    /** Checks GitHub for a newer launcher release and offers it in a dialog. */
    @UsedByGodot
    fun checkForLauncherUpdate(): Boolean {
        val host = activity ?: return false
        LauncherUpdater.checkOnStart(host)
        return true
    }

    @UsedByGodot
    fun getPojlibCompatibilityState(): String =
        if (PojlibRuntime.isInitialized()) "godot_host_ready" else "not_initialized"

    @UsedByGodot
    fun getMicrophonePermissionState(): String {
        val host = activity ?: return "unavailable"
        return if (host.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            "granted" else "denied"
    }

    @UsedByGodot
    fun requestMicrophoneAccess(): Boolean {
        val host = activity ?: return false
        if (getMicrophonePermissionState() == "granted") return true
        host.runOnUiThread {
            host.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_PERMISSION_REQUEST)
        }
        return true
    }

    @UsedByGodot
    fun openMicrophoneAppSettings(): Boolean {
        val host = activity ?: return false
        return runCatching {
            host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", host.packageName, null)))
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun copyInputReport(): Boolean {
        val host = activity ?: return false
        val candidates = listOf("previouslog.txt", "latestlog.txt")
            .map { File(Constants.USER_HOME, it) }
            .filter { it.isFile && it.length() > 0 }
            .sortedByDescending { it.lastModified() }
        val log = candidates.firstOrNull { file ->
            runCatching { file.useLines { lines -> lines.any { it.contains("VoxyQuest launch: game activity created") || it.contains("flatscreen input ready") } } }
                .getOrDefault(false)
        } ?: candidates.firstOrNull() ?: return false
        val report = runCatching { LaunchReview.diagnostics(log) }.getOrNull() ?: return false
        val clipboard = host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("VoxyQuest input report", report))
        return true
    }

    private fun latestCapturedLog(): File? {
        val latest = File(Constants.USER_HOME, "latestlog.txt")
        val previous = File(Constants.USER_HOME, "previouslog.txt")
        // Logger rotates the last game session when the launcher starts. An
        // empty/new launcher log should not hide the captured game log.
        val voxy = activity?.let { File(it.filesDir, "voxy-gles.txt") }
        val candidates = listOf(latest, previous).filter { it.isFile && it.length() > 0L }
        val compatibility = candidates.firstOrNull { it.name == "latestlog.txt" &&
            runCatching { it.useLines { lines -> lines.any { line -> line.contains("VoxyQuest launch: game activity created") } } }
                .getOrDefault(false) }
            ?: candidates.firstOrNull { it.name == "previouslog.txt" }
            ?: candidates.firstOrNull()
        if (voxy != null && voxy.isFile && voxy.length() > 0L &&
            (compatibility == null || voxy.lastModified() >= compatibility.lastModified() ||
             runCatching { compatibility.useLines { lines -> lines.none { it.contains("VoxyQuest launch: game activity created") } } }.getOrDefault(false))) return voxy
        return compatibility
    }

    @UsedByGodot
    fun getLatestLogInfoJson(): String {
        val log = latestCapturedLog()
        return JSONObject().put("available", log != null)
            .put("name", log?.name ?: "")
            .put("bytes", log?.length() ?: 0L).toString()
    }

    @UsedByGodot
    fun exportLatestLog(): Boolean {
        val host = activity ?: return false
        val log = latestCapturedLog() ?: return false
        return runCatching {
            host.startActivity(Intent(host, LogExportActivity::class.java)
                .putExtra("log_name", log.name))
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun isMicrosoftLoginConfigured(): Boolean = BuildConfig.MICROSOFT_CLIENT_ID.isNotBlank()

    @UsedByGodot
    fun startMicrosoftLogin(): Boolean {
        val hostActivity = activity ?: return false
        if (BuildConfig.MICROSOFT_CLIENT_ID.isBlank()) return false
        PojlibRuntime.initialize(hostActivity)
        return LoginHelper.startLogin(hostActivity, BuildConfig.MICROSOFT_CLIENT_ID)
    }

    @UsedByGodot
    fun cancelMicrosoftLogin() {
        LoginHelper.cancelLogin()
    }

    @UsedByGodot
    fun getMicrosoftLoginState(): String = LoginHelper.getStateName()

    @UsedByGodot
    fun getMicrosoftLoginMessage(): String = LoginHelper.getMessage()

    @UsedByGodot
    fun getMicrosoftLoginError(): String = LoginHelper.getError()

    @UsedByGodot
    fun getMicrosoftDeviceCode(): String = LoginHelper.getDeviceUserCode()

    @UsedByGodot
    fun getMicrosoftVerificationUrl(): String {
        val verificationUrl = LoginHelper.getVerificationUri()
        if (verificationUrl.isNotBlank()) return verificationUrl
        return if (LoginHelper.getDeviceUserCode().isNotBlank()) {
            MICROSOFT_DEVICE_LOGIN_FALLBACK
        } else {
            ""
        }
    }

    @UsedByGodot
    fun getMicrosoftLoginExpiresIn(): Int =
        LoginHelper.getDeviceCodeExpiresInSeconds().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    @UsedByGodot
    fun isMicrosoftSignedIn(): Boolean = LoginHelper.isSignedIn()

    @UsedByGodot
    fun getMicrosoftProfileName(): String = LoginHelper.getProfileName()

    @UsedByGodot
    fun getMicrosoftProfileUuid(): String = LoginHelper.getProfileUuid()

    @UsedByGodot
    fun isMicrosoftDemoMode(): Boolean = LoginHelper.isDemoMode()

    @UsedByGodot
    fun openMicrosoftLoginPage(): Boolean {
        val hostActivity = activity ?: return false
        val url = getMicrosoftVerificationUrl()
        if (url.isBlank()) return false
        val uri = Uri.parse(url)
        val host = uri.host?.lowercase() ?: return false
        if (uri.scheme != "https" || !(host == "microsoft.com" || host.endsWith(".microsoft.com") || host == "microsoftonline.com" || host.endsWith(".microsoftonline.com") || host == "live.com" || host.endsWith(".live.com"))) return false
        return runCatching {
            hostActivity.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
            true
        }.getOrDefault(false)
    }

    /** Read registry metadata without creating or rewriting instances.json. */
    @UsedByGodot
    fun getInstancesSnapshotJson(): String {
        val result = JSONObject().put("available", PojlibRuntime.isInitialized())
            .put("instances", JSONArray()).put("error", "")
        if (!PojlibRuntime.isInitialized()) return result.toString()
        return runCatching {
            val registry = File(Constants.USER_HOME, "instances.json")
            if (registry.isFile) {
                val saved = GsonUtils.jsonFileToObject(registry.path, MinecraftInstances::class.java)
                    ?: error("Invalid instance registry")
                val items = JSONArray()
                for (instance in saved.toArray()) {
                    items.put(JSONObject()
                        .put("name", instance.instanceName ?: "Unnamed instance")
                        .put("cover", runCatching { InstanceCover.file(instance.gameDir)?.takeIf { it.isFile }?.path }.getOrNull() ?: "")
                        .put("version", instance.versionName ?: "")
                        .put("loader", instance.loaderId())
                        .put("loader_build", VoxyQuestInstaller.currentBuild(instance))
                        .put("loader_policy", instance.loaderPolicy ?: "auto")
                        .put("installed", VoxyQuestInstaller.isInstalled(instance)))
                }
                result.put("instances", items)
            }
            result.toString()
        }.getOrElse {
            result.put("error", "Could not read saved instances").toString()
        }
    }

    @UsedByGodot
    fun getInstallVersionsJson(): String = activity?.let { LauncherOperations.versions(it) } ?: "[]"

    @UsedByGodot
    fun getNeoForgeVersionsJson(): String = JSONArray(VoxyQuestInstaller.neoForgeVersions()).toString()

    @UsedByGodot
    fun getNeoForgeVrVersionsJson(): String = JSONArray(VoxyQuestInstaller.neoForgeVrVersions()).toString()

    @UsedByGodot
    fun installInstance(name: String, version: String): Boolean {
        val host = activity ?: return false
        // VoxyQuestInstaller.install() calls PojlibRuntime.ensureInitialized(activity)
        // on the install worker. Do not reject the click merely because launcher
        // initialization has not completed yet.
        return LauncherOperations.install(host, name, version)
    }

    private val catalogs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val catalogTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val catalogWorker = java.util.concurrent.Executors.newSingleThreadExecutor()

    @UsedByGodot
    fun getLoaderBuilds(loader: String, minecraft: String): String {
        val key = "$loader/$minecraft"
        val timestamp = catalogTimes[key]
        if (timestamp != null && android.os.SystemClock.elapsedRealtime() - timestamp >= 3600000L) {
            catalogTimes.remove(key)
            catalogs.remove(key)
        }
        catalogs.putIfAbsent(key, "pending")?.let { return it }
        catalogWorker.execute {
            catalogs[key] = runCatching {
                val entries = pojlib.install.LoaderCatalog.builds(loader, minecraft)
                catalogTimes[key] = android.os.SystemClock.elapsedRealtime()
                JSONArray(entries).toString()
            }.getOrElse {
                catalogs.remove(key)
                return@execute
            }
        }
        return "pending"
    }

    @UsedByGodot
    fun installLoaderBuild(name: String, version: String, loader: String, build: String): Boolean {
        val host = activity ?: return false
        return LauncherOperations.install(host, name, version, loader, build)
    }

    @UsedByGodot
    fun installInstanceWithLoader(name: String, version: String, loader: String): Boolean {
        val host = activity ?: return false
        return LauncherOperations.install(host, name, version, loader)
    }

    @UsedByGodot
    fun getInstallSnapshotJson(): String = LauncherOperations.snapshot()

    @UsedByGodot
    fun renameInstance(oldName: String, newName: String): Boolean {
        if (!PojlibRuntime.isInitialized()) return false
        return LauncherOperations.renameInstance(oldName, newName)
    }

    @UsedByGodot
    fun removeInstance(name: String): Boolean {
        if (!PojlibRuntime.isInitialized()) return false
        return LauncherOperations.removeInstance(name)
    }

    @UsedByGodot
    fun getInstanceModsJson(name: String): String {
        if (!PojlibRuntime.isInitialized()) {
            return JSONObject().put("available", false).put("mods", JSONArray())
                .put("error", "Android runtime unavailable").toString()
        }
        return LauncherOperations.mods(name)
    }

    @UsedByGodot
    fun setNeoForgeModEnabled(name: String, filename: String, enabled: Boolean): String =
        runCatching { LauncherOperations.setModEnabled(name, filename, enabled) }
            .getOrElse { it.message ?: "Could not change the mod." }

    @UsedByGodot
    fun setModEnabled(name: String, filename: String, enabled: Boolean): String =
        runCatching { LauncherOperations.setModEnabled(name, filename, enabled) }
            .getOrElse { it.message ?: "Could not change the mod." }

    @UsedByGodot
    fun removeMod(name: String, filename: String): String =
        runCatching { LauncherOperations.removeMod(name, filename) }
            .getOrElse { it.message ?: "Could not remove the mod." }

    @UsedByGodot
    fun getModrinthSnapshotJson(): String = LauncherOperations.modrinthSnapshot()

    @UsedByGodot
    fun searchModrinthMods(instanceName: String, query: String, sort: String, category: String): Boolean {
        if (!PojlibRuntime.isInitialized()) return false
        return LauncherOperations.searchModrinth(instanceName, query, sort, category)
    }

    @UsedByGodot
    fun installModrinthMod(instanceName: String, projectId: String): Boolean {
        val host = activity ?: return false
        if (!PojlibRuntime.isInitialized()) return false
        return LauncherOperations.installModrinth(host, instanceName, projectId)
    }

    @UsedByGodot
    fun launchMinecraftVr(name: String): Boolean = launchMinecraft(name, true)

    @UsedByGodot
    fun launchMinecraftFlat(name: String): Boolean = launchMinecraft(name, false)

    /** Keep the last compatible driver separately for profiles without a Voxy device. */
    @UsedByGodot
    fun getRenderer(): String {
        val prefs = activity?.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return if (prefs?.getBoolean("voxy_auto", true) == true && hasVoxyPreview()) "voxy" else selectedRenderer().id
    }

    @UsedByGodot
    fun setRenderer(id: String): Boolean {
        val host = activity ?: return false
        if (id == "voxy") {
            if (!hasVoxyPreview()) return false
            host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean("voxy_auto", true).apply()
            return true
        }
        val renderer = Renderer.fromId(id)
        if (renderer.id != id) return false
        host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putBoolean("voxy_auto", false).putString(KEY_RENDERER, renderer.id).apply()
        return true
    }

    @UsedByGodot
    fun rendererForProfile(loader: String, version: String): String {
        if (getRenderer() == "voxy" && loader == "fabric" &&
            version in setOf("1.21.8", "1.21.10", "1.21.11")) return "voxy"
        return selectedRenderer().id
    }

    private fun selectedRenderer(): Renderer = Renderer.fromId(activity
        ?.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        ?.getString(KEY_RENDERER, null))

    @UsedByGodot
    fun retrySavedAccount(): Boolean {
        val host = activity ?: return false
        if (LoginHelper.isSignedIn() || MinecraftGameActivity.isRunning) return false
        return LoginHelper.restoreSession(host, BuildConfig.MICROSOFT_CLIENT_ID)
    }

    @UsedByGodot
    fun launcherLogoPath(): String = activity?.let { InstanceCover.logo(it).takeIf { file -> file.isFile }?.path } ?: ""

    @UsedByGodot
    fun editLauncherLogo(reset: Boolean): Boolean {
        val host = activity ?: return false
        return runCatching {
            val file = InstanceCover.logo(host)
            if (reset) return !file.exists() || file.delete()
            host.startActivity(Intent(host, ModImportActivity::class.java)
                .putExtra("instance_name", "").putExtra("logo", true))
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun importWorld(name: String): Boolean {
        val host = activity ?: return false
        if (!PojlibRuntime.isInitialized() || LauncherOperations.isBusy() || MinecraftGameActivity.isRunning) return false
        return runCatching {
            requireNotNull(InstanceCover.forName(name))
            host.startActivity(Intent(host, ModImportActivity::class.java)
                .putExtra("instance_name", name).putExtra("world", true))
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun editInstanceCover(name: String, reset: Boolean): Boolean {
        val host = activity ?: return false
        if (!PojlibRuntime.isInitialized() || LauncherOperations.isBusy() || MinecraftGameActivity.isRunning) return false
        return runCatching {
            val file = InstanceCover.forName(name) ?: return false
            if (reset) return !file.exists() || file.delete()
            host.startActivity(Intent(host, ModImportActivity::class.java)
                .putExtra("instance_name", name).putExtra("cover", true))
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun addInstanceMod(name: String): Boolean {
        val host = activity ?: return false
        if (!PojlibRuntime.isInitialized() || LauncherOperations.isBusy() || MinecraftGameActivity.isRunning) return false
        return runCatching {
            check(VoxyQuestInstaller.readRegistry().toArray().any { it.instanceName == name })
            host.startActivity(Intent(host, ModImportActivity::class.java).putExtra("instance_name", name))
            true
        }.getOrDefault(false)
    }

    private fun launchMinecraft(name: String, vr: Boolean): Boolean {
        val host = activity ?: return false
        if (!LoginHelper.isSignedIn() || LauncherOperations.isBusy() || MinecraftGameActivity.isRunning) return false
        return runCatching {
            val instance = VoxyQuestInstaller.readRegistry().toArray().firstOrNull { it.instanceName == name }
                ?: return false
            if (!VoxyQuestInstaller.isInstalled(instance)) return false
            val effective = rendererForProfile(instance.loaderId(), instance.versionName)
            if (effective == "voxy") {
                val account = pojlib.API.currentAcc ?: return false
                if (!account.isDemoMode && (account.expiresOn <= System.currentTimeMillis() ||
                        account.accessToken.isNullOrBlank() || account.uuid.isNullOrBlank())) return false
                val parent = File(Constants.USER_HOME, "instances").canonicalFile
                val game = File(instance.gameDir).canonicalFile
                if (!game.isDirectory || game == parent || !game.toPath().startsWith(parent.toPath())) return false
                val session = arrayOf(game.path, instance.versionName, account.username.orEmpty(),
                    account.uuid.orEmpty().replace("-", ""), account.accessToken.orEmpty(), account.isDemoMode.toString())
                // Preview classes are only staged in builds with the embedded runtime.
                Class.forName("dev.voxyquest.runtime.ClientActivity")
                    .getMethod("play", android.app.Activity::class.java, Array<String>::class.java, java.lang.Boolean.TYPE)
                    .invoke(null, host, session, vr)
                return true
            }
            if (vr && instance.loaderId() == "neoforge" &&
                !VoxyQuestInstaller.supportsNeoForgeVr(instance.versionName)) return false
            val intent = Intent(
                host,
                if (vr) MinecraftGameActivity::class.java else MinecraftFlatActivity::class.java,
            ).putExtra("instance_name", name)
                .putExtra(MinecraftGameActivity.EXTRA_RENDERER, effective)
            host.startActivity(intent)
            // Keep the Godot host Activity alive behind Minecraft. Finishing the Godot Activity
            // tears down the process on Android, which also terminates the Minecraft Activity.
            true
        }.getOrDefault(false)
    }

    @UsedByGodot
    fun sendKey(keyCode: Int, pressed: Boolean) {
        CallbackBridge.sendKeyPress(keyCode, CallbackBridge.getCurrentMods(), pressed)
    }

    @UsedByGodot
    fun sendMouseButton(button: Int, pressed: Boolean) {
        CallbackBridge.sendMouseButton(button, pressed)
    }

    @UsedByGodot
    fun sendCursorPosition(x: Float, y: Float) {
        CallbackBridge.sendCursorPos(x, y)
    }

    @UsedByGodot
    fun sendScroll(x: Float, y: Float) {
        CallbackBridge.sendScroll(x.toDouble(), y.toDouble())
    }
}
