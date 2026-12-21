class_name VoxyQuestRuntimeBridge
extends RefCounted

const PLUGIN_NAME := "VoxyQuestBridge"
const BUNDLED_INSTALL_VERSIONS := [
	"1.21.11",
	"1.21.10",
	"1.21.8",
	"1.21.5",
	"1.21.4",
	"1.21.1",
	"1.20.6",
	"1.20.4",
	"1.20.1",
	"1.19.4",
	"1.19.2",
]
const NEOFORGE_INSTALL_VERSIONS := ["1.21.8", "1.21.5", "1.21.4", "1.21.1"]
const NEOFORGE_VR_VERSIONS := ["1.21.8", "1.21.5", "1.21.4", "1.21.1"]

var _plugin: Object = null
var _install_request_error := ""

func _init() -> void:
	_refresh_plugin()

## Android plugins can finish registering after this RefCounted is constructed.
## Re-check the singleton instead of permanently caching an early null result.
func _refresh_plugin() -> Object:
	if _plugin == null and Engine.has_singleton(PLUGIN_NAME):
		_plugin = Engine.get_singleton(PLUGIN_NAME)
	return _plugin

## Godot Android plugin methods live on JNISingleton as Java methods. Object.has_method()
## does not report those methods, so use has_java_method() when the singleton provides it.
## The Object fallback keeps desktop/headless test doubles working.
func _plugin_has_method(plugin: Object, method_name: StringName) -> bool:
	if plugin == null:
		return false
	if plugin.has_method("has_java_method"):
		return bool(plugin.call("has_java_method", method_name))
	return plugin.has_method(method_name)

func has_voxy_preview() -> bool:
	var plugin := _refresh_plugin()
	return _plugin_has_method(plugin, &"hasVoxyPreview") and bool(plugin.call("hasVoxyPreview"))

func open_voxy_preview() -> bool:
	return has_voxy_preview() and bool(_plugin.call("openVoxyPreview"))

func is_available() -> bool:
	# On Android, keep launcher actions available while the Godot plugin finishes
	# attaching. Individual actions still verify the singleton before invoking it.
	return _refresh_plugin() != null or OS.get_name() == "Android"

func initialize() -> bool:
	var plugin: Object = _refresh_plugin()
	if plugin == null:
		return false
	return bool(plugin.initializePojlib())

func get_info() -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if plugin == null:
		return {
			"available": false,
			"engine": "Godot",
			"bridge_version": "none",
			"pojlib": "not_loaded"
		}

	return {
		"available": true,
		"engine": str(plugin.getHostEngine()),
		"bridge_version": str(plugin.getBridgeVersion()),
		"pojlib": str(plugin.getPojlibCompatibilityState())
	}

func copy_input_report() -> bool:
	var plugin: Object = _refresh_plugin()
	return plugin != null and _plugin_has_method(plugin, &"copyInputReport") and bool(plugin.copyInputReport())

func get_latest_log_info() -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getLatestLogInfoJson"):
		return {"available": false, "name": "", "bytes": 0}
	var parsed: Variant = JSON.parse_string(str(plugin.getLatestLogInfoJson()))
	return parsed if parsed is Dictionary else {"available": false, "name": "", "bytes": 0}

func export_latest_log() -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"exportLatestLog") and bool(plugin.exportLatestLog())

func get_microphone_permission_state() -> String:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getMicrophonePermissionState"):
		return "unavailable"
	return str(plugin.getMicrophonePermissionState())

func request_microphone_access() -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"requestMicrophoneAccess") and bool(plugin.requestMicrophoneAccess())

func open_microphone_app_settings() -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"openMicrophoneAppSettings") and bool(plugin.openMicrophoneAppSettings())

func is_microsoft_login_configured() -> bool:
	var plugin: Object = _refresh_plugin()
	return plugin != null and bool(plugin.isMicrosoftLoginConfigured())

func start_microsoft_login() -> bool:
	var plugin: Object = _refresh_plugin()
	if plugin == null:
		return false
	return bool(plugin.startMicrosoftLogin())

func cancel_microsoft_login() -> void:
	var plugin: Object = _refresh_plugin()
	if plugin != null:
		plugin.cancelMicrosoftLogin()

func open_microsoft_login_page() -> bool:
	var plugin: Object = _refresh_plugin()
	if plugin == null:
		return false
	return bool(plugin.openMicrosoftLoginPage())

func get_microsoft_login_snapshot() -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if plugin == null:
		return {
			"configured": false,
			"state": "unavailable",
			"message": "Android bridge unavailable.",
			"error": "",
			"device_code": "",
			"verification_url": "",
			"expires_in": 0,
			"signed_in": false,
			"profile_name": "",
			"profile_uuid": "",
			"demo_mode": false
		}

	return {
		"configured": bool(plugin.isMicrosoftLoginConfigured()),
		"state": str(plugin.getMicrosoftLoginState()),
		"message": str(plugin.getMicrosoftLoginMessage()),
		"error": str(plugin.getMicrosoftLoginError()),
		"device_code": str(plugin.getMicrosoftDeviceCode()),
		"verification_url": str(plugin.getMicrosoftVerificationUrl()),
		"expires_in": int(plugin.getMicrosoftLoginExpiresIn()),
		"signed_in": bool(plugin.isMicrosoftSignedIn()),
		"profile_name": str(plugin.getMicrosoftProfileName()),
		"profile_uuid": str(plugin.getMicrosoftProfileUuid()),
		"demo_mode": bool(plugin.isMicrosoftDemoMode())
	}

func send_key(key_code: int, pressed: bool) -> void:
	var plugin: Object = _refresh_plugin()
	if plugin != null:
		plugin.sendKey(key_code, pressed)

func send_mouse_button(button: int, pressed: bool) -> void:
	var plugin: Object = _refresh_plugin()
	if plugin != null:
		plugin.sendMouseButton(button, pressed)

func send_cursor_position(x: float, y: float) -> void:
	var plugin: Object = _refresh_plugin()
	if plugin != null:
		plugin.sendCursorPosition(x, y)

func send_scroll(x: float, y: float) -> void:
	var plugin: Object = _refresh_plugin()
	if plugin != null:
		plugin.sendScroll(x, y)

## Read-only metadata; tokens and filesystem paths stay on Android.
func get_instance_snapshot() -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getInstancesSnapshotJson"):
		return {"available": false, "instances": [], "error": ""}
	var parsed: Variant = JSON.parse_string(str(plugin.getInstancesSnapshotJson()))
	if not parsed is Dictionary or not parsed.get("instances", null) is Array:
		return {"available": true, "instances": [], "error": "Invalid instance response"}
	return parsed

func get_install_versions() -> Array:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getInstallVersionsJson"):
		return BUNDLED_INSTALL_VERSIONS.duplicate()
	var json := JSON.new()
	if json.parse(str(plugin.getInstallVersionsJson())) == OK:
		var parsed: Variant = json.data
		if parsed is Array and not parsed.is_empty():
			return parsed
	# The same versions are bundled in assets/voxyquest/runtime_mods.json. Keep the
	# installer usable if the Android bridge returns an empty catalog response.
	return BUNDLED_INSTALL_VERSIONS.duplicate()

func get_neoforge_versions() -> Array:
	var plugin: Object = _refresh_plugin()
	if _plugin_has_method(plugin, &"getNeoForgeVersionsJson"):
		var parsed: Variant = JSON.parse_string(str(plugin.getNeoForgeVersionsJson()))
		if parsed is Array and not parsed.is_empty():
			return parsed
	return NEOFORGE_INSTALL_VERSIONS.duplicate()

func get_neoforge_vr_versions() -> Array:
	var plugin: Object = _refresh_plugin()
	if _plugin_has_method(plugin, &"getNeoForgeVrVersionsJson"):
		var parsed: Variant = JSON.parse_string(str(plugin.getNeoForgeVrVersionsJson()))
		if parsed is Array:
			return parsed
	return NEOFORGE_VR_VERSIONS.duplicate()

func install_instance(instance_name: String, version: String, loader: String = "fabric") -> bool:
	var plugin: Object = _refresh_plugin()
	_install_request_error = ""
	if plugin == null:
		_install_request_error = "The Android runtime is missing or has not loaded. Install an APK that includes VoxyQuestBridge and Pojlib."
		return false
	if not _plugin_has_method(plugin, &"installInstance"):
		_install_request_error = "This APK contains an older runtime without instance installation. Update the complete APK."
		return false
	# Do not block the request on launcher-side initialization. The Android
	# installer worker initializes Pojlib itself before downloading anything.
	if loader == "neoforge":
		if not _plugin_has_method(plugin, &"installInstanceWithLoader"):
			_install_request_error = "This APK does not contain the NeoForge installer. Update the complete APK."
			return false
		return bool(plugin.installInstanceWithLoader(instance_name, version, loader))
	return bool(plugin.installInstance(instance_name, version))

func get_install_snapshot() -> Dictionary:
	if not _install_request_error.is_empty():
		return {"state": "error", "message": _install_request_error}
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getInstallSnapshotJson"):
		if OS.get_name() == "Android":
			return {"state": "idle", "message": "Android installer not connected. Tap Install to check again, or update the complete APK."}
		return {"state": "unavailable", "message": "Installation is available in the Android launcher."}
	var parsed: Variant = JSON.parse_string(str(plugin.getInstallSnapshotJson()))
	return parsed if parsed is Dictionary else {"state": "error", "message": "Invalid installer response."}

func rename_instance(old_name: String, new_name: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"renameInstance") and bool(plugin.renameInstance(old_name, new_name))

func remove_instance(instance_name: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"removeInstance") and bool(plugin.removeInstance(instance_name))

func get_instance_mods(instance_name: String) -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getInstanceModsJson"):
		return {"available": false, "mods": [], "error": "Android runtime unavailable"}
	var parsed: Variant = JSON.parse_string(str(plugin.getInstanceModsJson(instance_name)))
	if not parsed is Dictionary or not parsed.get("mods", null) is Array:
		return {"available": true, "mods": [], "error": "Invalid mods response"}
	return parsed

func set_mod_enabled(instance_name: String, filename: String, enabled: bool) -> String:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"setModEnabled"):
		return "Update the Android runtime to manage mods."
	return str(plugin.setModEnabled(instance_name, filename, enabled))

func remove_mod(instance_name: String, filename: String) -> String:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"removeMod"):
		return "Update the Android runtime to remove mods."
	return str(plugin.removeMod(instance_name, filename))

func launch_minecraft_vr(instance_name: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"launchMinecraftVr") and bool(plugin.launchMinecraftVr(instance_name))

func launch_minecraft_flat(instance_name: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"launchMinecraftFlat") and bool(plugin.launchMinecraftFlat(instance_name))

## Voxy selects a verified Fabric device or the saved compatibility driver.
func profile_renderer(loader: String, version: String) -> String:
	var plugin: Object = _refresh_plugin()
	if _plugin_has_method(plugin, &"rendererForProfile"):
		return str(plugin.rendererForProfile(loader, version))
	return ""

func get_renderer() -> String:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getRenderer"):
		return "ltw"
	return str(plugin.getRenderer())

func set_renderer(renderer_id: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"setRenderer") and bool(plugin.setRenderer(renderer_id))

func add_instance_mod(instance_name: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"addInstanceMod") and bool(plugin.addInstanceMod(instance_name))

func get_modrinth_snapshot() -> Dictionary:
	var plugin: Object = _refresh_plugin()
	if not _plugin_has_method(plugin, &"getModrinthSnapshotJson"):
		return {"search_state": "unavailable", "search_message": "Modrinth search requires the Android build.", "results": [], "install_state": "idle", "install_message": ""}
	var parsed: Variant = JSON.parse_string(str(plugin.getModrinthSnapshotJson()))
	return parsed if parsed is Dictionary else {"search_state": "error", "search_message": "Invalid Modrinth response.", "results": [], "install_state": "idle", "install_message": ""}

func search_modrinth_mods(instance_name: String, query: String, sort := "relevance", category := "all") -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"searchModrinthMods") and bool(plugin.searchModrinthMods(instance_name, query, sort, category))

func install_modrinth_mod(instance_name: String, project_id: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"installModrinthMod") and bool(plugin.installModrinthMod(instance_name, project_id))

func edit_instance_cover(instance_name: String, reset: bool) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"editInstanceCover") and bool(plugin.editInstanceCover(instance_name, reset))

func loader_builds(loader: String, minecraft: String) -> String:
	var plugin := _refresh_plugin()
	if not _plugin_has_method(plugin, &"getLoaderBuilds"):
		return "[]"
	return str(plugin.getLoaderBuilds(loader, minecraft))

func install_build(profile: String, minecraft: String, loader: String, build: String) -> bool:
	var plugin := _refresh_plugin()
	return _plugin_has_method(plugin, &"installLoaderBuild") and bool(plugin.installLoaderBuild(profile, minecraft, loader, build))

func launcher_logo_path() -> String:
	var plugin: Object = _refresh_plugin()
	return str(plugin.launcherLogoPath()) if _plugin_has_method(plugin, &"launcherLogoPath") else ""

func edit_launcher_logo(reset: bool) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"editLauncherLogo") and bool(plugin.editLauncherLogo(reset))

func import_world(instance: String) -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"importWorld") and bool(plugin.importWorld(instance))

func retry_saved_account() -> bool:
	var plugin: Object = _refresh_plugin()
	return _plugin_has_method(plugin, &"retrySavedAccount") and bool(plugin.retrySavedAccount())
