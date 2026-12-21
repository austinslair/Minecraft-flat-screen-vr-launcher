extends SceneTree

class FakeRuntime extends RefCounted:
	var renderer := "voxy"
	var snapshot := {"available": true, "instances": [], "error": ""}
	var auth := {"configured": true, "state": "idle", "signed_in": false, "device_code": "", "profile_name": ""}
	var renamed := false
	var removed := false
	var last_mode := ""
	var imported := ""
	var install_args: Array = []
	var install_state := "idle"
	var accept_install := true
	var install_calls := 0
	var microphone_allowed := false
	var searched := ""
	var last_sort := ""
	var last_category := ""
	var modrinth_installed := ""
	var mod_reads := 0
	var mod_changed := ""
	var mod_removed := ""
	var log_exported := false
	func is_available() -> bool:
		return true
	func initialize() -> bool:
		return true
	func get_info() -> Dictionary:
		return {"available": true, "engine": "Godot", "bridge_version": "test", "pojlib": "godot_host_ready"}
	func get_latest_log_info() -> Dictionary:
		return {"available": true, "name": "previouslog.txt", "bytes": 4096}
	func export_latest_log() -> bool:
		log_exported = true
		return true
	func get_microphone_permission_state() -> String:
		return "granted" if microphone_allowed else "denied"
	func request_microphone_access() -> bool:
		microphone_allowed = true
		return true
	func open_microphone_app_settings() -> bool:
		return true
	func get_instance_snapshot() -> Dictionary:
		return snapshot
	func loader_builds(loader: String, _mc: String) -> String:
		return '["21.5.3","21.5.2-beta"]' if loader == "neoforge" else '["0.16.14","0.16.9"]'
	func get_install_versions() -> Array:
		return ["test"]
	func get_neoforge_versions() -> Array:
		return ["1.21.5", "1.21.4", "1.21.1"]
	func get_neoforge_vr_versions() -> Array:
		return ["1.21.5", "1.21.4", "1.21.1"]
	func get_install_snapshot() -> Dictionary:
		return {"state": install_state, "message": "", "installed_name": ""}
	func install_instance(_name: String, _version: String, _loader: String = "fabric") -> bool:
		install_calls += 1
		install_args = [_name, _version] if _loader == "fabric" else [_name, _version, _loader]
		return accept_install
	func rename_instance(old_name: String, new_name: String) -> bool:
		for item in snapshot.instances:
			if item.name == old_name:
				item.name = new_name
				renamed = true
				return true
		return false
	func remove_instance(name: String) -> bool:
		for index in range(snapshot.instances.size() - 1, -1, -1):
			if snapshot.instances[index].name == name:
				snapshot.instances.remove_at(index)
				removed = true
				return true
		return false
	func get_instance_mods(_name: String) -> Dictionary:
		mod_reads += 1
		return {"available": true, "mods": ["Vivecraft.jar", "example.jar"], "profiles": [
			{"enabled": true, "title": "Vivecraft"}, {"enabled": true, "title": "Example"}], "error": ""}
	func set_mod_enabled(_name: String, filename: String, enabled: bool) -> String:
		mod_changed = "%s:%s" % [filename, str(enabled)]
		return "Changed"
	func remove_mod(_name: String, filename: String) -> String:
		mod_removed = filename
		return "Removed"
	func get_modrinth_snapshot() -> Dictionary:
		return {"search_state": "ready", "search_instance": "My saved world", "search_message": "", "results": [{"id": "AANobbMI", "title": "Sodium", "description": "Rendering optimization"}], "install_state": "idle", "install_message": ""}
	func search_modrinth_mods(_name: String, query: String, sort := "relevance", category := "all") -> bool:
		searched = query
		last_sort = sort
		last_category = category
		return true
	func install_modrinth_mod(_name: String, project: String) -> bool:
		modrinth_installed = project
		return true
	func get_microsoft_login_snapshot() -> Dictionary:
		return auth
	func start_microsoft_login() -> bool:
		auth.state = "starting"
		return true
	func open_microsoft_login_page() -> bool:
		return true
	func cancel_microsoft_login() -> void:
		auth.state = "cancelled"
	func launch_minecraft_vr(_name: String) -> bool:
		last_mode = "vr"
		return true
	func launch_minecraft_flat(_name: String) -> bool:
		last_mode = "flat"
		return true
	func add_instance_mod(name: String) -> bool:
		imported = name
		return true
	func get_renderer() -> String:
		return renderer
	func set_renderer(renderer_id: String) -> bool:
		renderer = renderer_id
		return true

class CatalogPlugin extends RefCounted:
	var response := "[]"
	var neoforge_response := "[]"
	var neoforge_vr_response := "[]"
	func getInstallVersionsJson() -> String:
		return response
	func getNeoForgeVersionsJson() -> String:
		return neoforge_response
	func getNeoForgeVrVersionsJson() -> String:
		return neoforge_vr_response

func _initialize() -> void:
	call_deferred("run_checks")

func _check_mod_inventory() -> void:
	var catalog := preload("res://scripts/mod_inventory.gd").new()
	catalog.read({"mods": ["a.jar", "b.jar.disabled", "c.jar"], "profiles": [
		{"title": "Tool", "version": "1.8"}, {"title": "Tool"}]})
	assert(catalog.enabled_count == 2)
	assert(catalog.matching("", 3, false).size() == 2)
	assert(catalog.matching("1.8", 1, false).size() == 1)
	assert(catalog.matching("b.jar", 2, false).size() == 1)
	assert(catalog.manifest().contains("disabled | b.jar.disabled"))

func _check_library_index() -> void:
	var library := preload("res://scripts/library_index.gd").new()
	library.prefs = ConfigFile.new()
	library.update([{"name":"Ridge 10", "loader":"neoforge", "version":"1.21.8"}, {"name":"Ridge 2"}])
	library.prefs.set_value("favorites", "Ridge 2".uri_encode(), true)
	library.prefs.set_value("recent", "Ridge 10".uri_encode(), 42)
	assert(library.visible_entries("Forge  ", false, 0).size() == 1)
	assert(library.visible_entries("1.21.8", true, 0).is_empty())
	assert(library.visible_entries("", false, 1)[0].name == "Ridge 2")
	assert(library.visible_entries("", false, 2)[0].name == "Ridge 10")
	assert(library.visible_entries("", true, 0).size() == 1)

func run_checks() -> void:
	_check_library_index()
	_check_mod_inventory()
	create_timer(10).timeout.connect(func(): quit(1))
	var bridge := VoxyQuestRuntimeBridge.new()
	bridge._plugin = null
	assert(not bridge.get_install_versions().is_empty())
	bridge._plugin = RefCounted.new()
	assert(not bridge.get_install_versions().is_empty())
	var catalog := CatalogPlugin.new()
	bridge._plugin = catalog
	assert(not bridge.get_install_versions().is_empty())
	catalog.response = "invalid json"
	assert(not bridge.get_install_versions().is_empty())
	catalog.response = '["1.20.1"]'
	assert(bridge.get_install_versions() == ["1.20.1"])
	catalog.neoforge_response = '["1.21.5", "1.21.4", "1.21.1"]'
	catalog.neoforge_vr_response = '["1.21.5", "1.21.4", "1.21.1"]'
	assert(bridge.get_neoforge_versions().size() == 3)
	assert(bridge.get_neoforge_vr_versions().has("1.21.4"))
	var ui = load("res://scenes/main.tscn").instantiate()
	root.add_child(ui)
	await process_frame
	assert(ui.get_node("Play").disabled)
	var menu = ui.get_node("RidgeMenu")
	assert(menu.visible and menu.get_node("Play").disabled)
	for key in ["Play", "Instances", "Mods", "Settings", "Accounts", "VR", "Flat"]:
		assert(menu.get_node(key).icon != null)
	menu.get_node("Flat").pressed.emit()
	assert(ui.play_mode == "flat" and ui.get_node("PlayMode").selected == 1)
	menu.get_node("VR").pressed.emit()
	assert(ui.play_mode == "vr" and ui.get_node("PlayMode").selected == 0)
	menu.get_node("Instances").pressed.emit()
	assert(not menu.visible and ui.library_home.visible)
	ui.get_node("ReturnToMenu").pressed.emit()
	assert(menu.visible)
	assert(ui.get_node("AccountTitle").text == "Not Signed In")
	assert(ui.get_node_or_null("Avatar") == null)
	assert(ui.get_node_or_null("NewsCard0") == null)
	assert(ui.get_node_or_null("Version") == null)
	assert(ui.get_node("Home").get_theme_stylebox("normal").bg_color.a > 0)
	assert(ui.get_node("Home").position.y < 170)
	assert(ui.get_node("Instances").position.y >= ui.get_node("Home").get_rect().end.y)
	assert(ui.get_node("LibraryHome").visible)
	assert(ui.get_node("AccountTitle").clip_text)
	ui._open_section("Instances")
	assert(ui.install_version.item_count > 0)
	assert(ui.install_submit.disabled)
	assert(ui.instance_empty_hint.text.contains("Android runtime"))
	assert(ui.instance_list.visible)
	ui._open_section("Home")
	assert(ui.get_node("LibraryHome").visible)

	var fake := FakeRuntime.new()
	ui.runtime = fake
	ui._open_section("Mods")
	assert(ui.workspace_body.find_children("*", "Button", true, false).size() == 1)
	ui._open_section("Instances")
	assert(ui.instance_empty_hint.visible)
	fake.snapshot.error = "Could not read saved instances"
	ui._refresh_instances()
	assert(ui.instance_empty_hint.text == "Could not read saved instances")
	fake.snapshot.error = ""
	ui._refresh_instances()
	ui._open_section("Home")
	ui._refresh_instances()
	assert(ui.get_node("InstanceEmpty").text == "No instances installed")

	fake.snapshot.instances = [{"name": "My saved world", "version": "test", "installed": true}]
	ui._refresh_instances()
	assert(ui.library_grid.find_children("*", "Button", true, false).size() >= 1)
	await process_frame
	assert(ui.library_grid.get_child(0).get_child(0).size.y < 50)
	assert(ui._initial_selection("", false) == "My saved world")
	assert(ui._initial_selection("", true) == "")
	assert(ui._initial_selection("My saved world", false) == "My saved world")
	ui._select_library_instance("My saved world")
	assert(ui.library_launch_button.disabled)
	ui.selected_name = ""
	ui._refresh_instances()
	assert(ui.get_node("QuickEmpty").text == "No version selected")
	assert(ui.get_node("Play").disabled)

	ui._navigate(ui.get_node("Instances"))
	assert(ui.current_section == "Instances")
	assert(ui.workspace.visible)
	assert(ui.instance_list.get_item_count() == 1)
	fake.accept_install = false
	ui.install_name.text = "Rejected instance"
	ui.install_submit.pressed.emit()
	assert(ui.install_status.text.contains("rejected"))
	ui._poll_install()
	assert(ui.install_status.text.contains("rejected"))
	assert(ui.get_node("ActionDialog").visible)
	ui.get_node("ActionDialog").hide()
	fake.accept_install = true
	ui.install_submit.pressed.emit()
	assert(fake.install_args == ["Rejected instance", "test"])
	assert(ui.install_status.text == "Preparing installation…")
	ui.install_name.text = ""
	var previous_calls := fake.install_calls
	ui.install_submit.pressed.emit()
	assert(fake.install_calls == previous_calls + 1)
	assert(fake.install_args == ["Minecraft test", "test"])
	assert(ui.install_submit.action_mode == BaseButton.ACTION_MODE_BUTTON_PRESS)
	ui.install_loader.select(1)
	ui._on_install_loader_selected(1)
	assert(ui.install_version.item_count == 3)
	assert(ui.create_build.get_item_metadata(0) == "auto")
	assert(ui.create_build.get_item_metadata(1) == "bundled")
	ui.create_build.item_selected.emit(2)
	assert(ui.create_build.policy == "21.5.3")
	ui.install_version.item_selected.emit(0)
	assert(ui.create_build.policy == "auto")
	assert(ui.install_version.get_item_text(0) == "1.21.5")
	assert(ui.install_version.get_item_text(1) == "1.21.4")
	assert(ui.install_version.get_item_text(2) == "1.21.1")
	ui.install_name.text = "NeoForge test"
	ui.install_submit.pressed.emit()
	assert(fake.install_args == ["NeoForge test", "1.21.5", "neoforge"])
	ui.install_version.select(1)
	ui.install_name.text = "NeoForge 1.21.4 test"
	ui.install_submit.pressed.emit()
	assert(fake.install_args == ["NeoForge 1.21.4 test", "1.21.4", "neoforge"])
	ui.install_loader.select(0)
	ui._on_install_loader_selected(0)


	await process_frame
	await process_frame
	assert(ui.workspace_body.get_parent() is ScrollContainer)
	assert(ui.workspace_body.size.x <= ui.workspace.size.x)
	assert(ui.install_submit.get_global_rect().end.x <= ui.workspace.get_global_rect().end.x)
	assert(ui.instance_list.get_item_text(0).contains("My saved world"))
	ui._on_instance_selected(0)
	assert(ui.selected_name == "My saved world")
	assert(ui.instance_rename.text == "My saved world")
	(ui.workspace_body.get_parent() as ScrollContainer).scroll_vertical = 250
	ui._open_section("Home")
	ui._open_section("Instances")
	await process_frame
	await process_frame
	assert((ui.workspace_body.get_parent() as ScrollContainer).scroll_vertical == 0)
	assert(ui.instance_list.is_visible_in_tree())
	assert(ui.instance_list.get_selected_items()[0] == 0)
	assert(ui.instance_list.get_global_rect().intersection((ui.workspace_body.get_parent() as ScrollContainer).get_global_rect()).size.y > 100)


	ui._sync_account({"signed_in": true, "profile_name": "Test player"})
	assert(ui.get_node("AccountTitle").text == "Test player")
	assert(not ui.get_node("Play").disabled)
	ui.play_mode = "flat"
	ui._on_play_pressed()
	assert(fake.last_mode == "flat")
	ui.play_mode = "vr"
	ui._on_play_pressed()
	assert(fake.last_mode == "vr")
	fake.snapshot.instances[0].installed = false
	ui._refresh_instances()
	assert(ui.get_node("PlaybarCaption").text == "REPAIR REQUIRED")
	fake.snapshot.instances[0].installed = true
	fake.install_state = "installing"
	ui._poll_install()
	assert(ui.get_node("Play").disabled)
	fake.install_state = "error"
	ui._poll_install()
	assert(not ui.get_node("Play").disabled)
	fake.install_state = "idle"
	ui._repair_selected_instance()
	assert(fake.install_args == [ui.selected_name, "test"])

	ui._navigate(ui.get_node("Mods"))
	assert(ui.current_section == "Mods")
	await process_frame
	assert(ui.modrinth_sort.size.y < 65)
	assert(ui.modrinth_category.size.y < 65)
	assert(not ui.has_node("HomeTools"))
	assert(not menu.visible and ui.workspace.visible)
	var reads := fake.mod_reads
	ui.installed_mod_search.text = "example"
	ui._filter_mods()
	assert(ui.mods_list.item_count == 1 and fake.mod_reads == reads)
	ui.installed_mod_search.text = ""
	ui._filter_mods()
	assert(ui.mods_list.get_item_count() == 2)
	assert(ui.mods_list.get_item_icon(0) != null)
	ui.mods_list.select(1)
	ui._on_installed_mod_selected(1)
	assert(ui.mod_toggle_button.disabled and ui.mod_remove_button.disabled)
	ui._toggle_selected_mod()
	ui._request_remove_mod()
	assert(fake.mod_changed.is_empty() and ui.pending_mod_remove.is_empty())
	ui.mods_list.select(0)
	ui._on_installed_mod_selected(0)
	assert(not ui.mod_toggle_button.disabled and not ui.mod_remove_button.disabled)
	ui._toggle_selected_mod()
	assert(fake.mod_changed == "example.jar:false")
	ui.mods_list.select(0)
	ui._request_remove_mod()
	ui._confirm_remove_mod()
	assert(fake.mod_removed == "example.jar")
	ui._add_mod()
	assert(fake.imported == ui.selected_name)
	var discover = ui.workspace_body.find_child("DiscoverTab", true, false)
	discover.button_pressed = true
	discover.pressed.emit()
	await process_frame
	assert(ui.modrinth_search.is_visible_in_tree() and not ui.mods_list.is_visible_in_tree())
	ui.modrinth_search.text = "Sodium"
	ui.modrinth_sort.select(1)
	ui.modrinth_category.select(1)
	ui._search_modrinth()
	assert(fake.searched == "Sodium")
	assert(fake.last_sort == "downloads" and fake.last_category == "optimization")
	ui._poll_modrinth()
	assert(ui.modrinth_results.get_child_count() == 1)
	assert((ui.modrinth_results.get_child(0) as Button).icon != null)
	ui._select_modrinth_result(0)
	assert(not ui.modrinth_project_button.disabled)
	assert(ui.modrinth_details.text.contains("Rendering optimization"))
	ui._update_modrinth_install_button()
	ui._install_modrinth()
	assert(fake.modrinth_installed == "AANobbMI")

	for section in ["Home", "Instances", "Mods", "Accounts", "Settings"]:
		ui._open_section(section)
		await process_frame
		await process_frame
		assert(ui.get_node("Play").is_visible_in_tree())
		assert(ui.get_node("PlayMode").is_visible_in_tree())
		assert(ui.get_node("Play").get_global_rect().end.x <= ui.workspace.get_global_rect().position.x)
		assert(ui.workspace_body.size.x <= ui.workspace.size.x)
		assert(ui.get_node("PageTitle").text == ("Overview" if section == "Home" else section))
	ui.get_node("PlayMode").item_selected.emit(1)
	assert(ui.play_mode == "flat")
	ui.get_node("PlayMode").item_selected.emit(0)
	assert(ui.play_mode == "vr")
	ui._navigate(ui.get_node("Accounts"))
	assert(ui.current_section == "Accounts")
	assert(ui.account_page_action != null)

	ui._navigate(ui.get_node("Settings"))
	assert(ui.current_section == "Settings")
	assert(ui.workspace_title.text == "Settings")
	var renderer_picker: OptionButton = ui.find_child("RendererPicker", true, false)
	assert(renderer_picker != null and renderer_picker.selected == 0)
	assert(renderer_picker.get_item_text(0).begins_with("Voxy GLES"))
	renderer_picker.item_selected.emit(1)
	assert(fake.renderer == "ltw")
	renderer_picker.item_selected.emit(2)
	assert(fake.renderer == "mobileglues")
	assert(ui.renderer_status.text.contains("MobileGlues"))
	ui._render_settings_page()
	assert(ui.find_child("RendererPicker", true, false).selected == 2)
	ui.find_child("RendererPicker", true, false).item_selected.emit(0)
	assert(fake.renderer == "voxy")
	assert(ui.renderer_status.text.contains("Voxy GLES"))
	assert(not ui.settings_log_export_button.disabled)
	ui.settings_log_export_button.pressed.emit()
	assert(fake.log_exported)
	assert(ui.settings_log_status.text.contains("Downloads"))
	assert(ui.microphone_status.text.contains("off"))
	ui.microphone_grant_button.pressed.emit()
	ui._refresh_microphone_status()
	assert(ui.microphone_status.text.contains("allowed"))
	assert(ui.microphone_grant_button.disabled)

	ui._navigate(ui.get_node("Home"))
	assert(ui.current_section == "Home")
	assert(not ui.workspace.visible)

	ui._rename_instance_to("Summit")
	assert(fake.renamed and ui.selected_name == "Summit")
	assert(ui._cover_texture("Summit") is AtlasTexture)
	var test_image := Image.create(16, 12, false, Image.FORMAT_RGB8)
	var test_path := "user://test-cover-%d.jpg" % Time.get_ticks_usec()
	assert(test_image.save_jpg(test_path) == OK)
	fake.snapshot.instances[0]["cover"] = test_path
	ui._refresh_instances()
	assert(ui._cover_texture("Summit").get_width() == 16)
	fake.snapshot.instances[0].erase("cover")
	DirAccess.remove_absolute(ProjectSettings.globalize_path(test_path))
	ui._refresh_instances()
	assert(ui._cover_texture("Summit") is AtlasTexture)
	assert(ui.library_inspector.find_child("CoverName", true, false).text == "Summit")
	fake.snapshot.error = "Read failed"
	ui._refresh_instances()
	assert(ui.get_node("InstanceEmpty").text == "Could not load instances")
	ui._sync_account({"signed_in": false})
	assert(ui.get_node("Play").disabled)
	assert(ui.get_node("AccountTitle").text == "Not Signed In")
	print("PASS: interactive tabs, instance selection, mods/account/settings pages, Play gating")
	quit()
