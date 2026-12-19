extends SceneTree
## Capture real Godot frames for design review. Uses only test runtime data.
func _initialize() -> void:
	call_deferred("capture")

func capture() -> void:
	var output := OS.get_environment("VOXYQUEST_PREVIEW_DIR")
	if output.is_empty():
		output = "user://ui-previews"
	DirAccess.make_dir_recursive_absolute(output)
	var ui = load("res://scenes/main.tscn").instantiate()
	root.add_child(ui)
	await process_frame
	var fake = load("res://tests/home_smoke.gd").FakeRuntime.new()
	ui.runtime = fake
	ui._refresh_instances()
	ui._refresh_auth_ui()
	for section in ["Home", "Instances", "Mods", "Accounts", "Settings"]:
		ui._open_section(section)
		await process_frame
		await process_frame
		await RenderingServer.frame_post_draw
		root.get_texture().get_image().save_png(output.path_join(section.to_lower() + ".png"))
	fake.snapshot.instances = [
		{"name": "My saved world", "version": "1.20.1", "installed": true},
		{"name": "Creative", "version": "1.21.8", "loader": "neoforge", "installed": true},
		{"name": "Sky islands", "version": "1.21.11", "installed": true}
	]
	ui._open_section("Instances")
	ui._on_instance_selected(0)
	await process_frame
	await process_frame
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(output.path_join("library.png"))
	ui._open_section("Home")
	await process_frame
	await process_frame
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(output.path_join("dashboard.png"))
	ui._return_to_menu()
	await process_frame
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(output.path_join("ridge.png"))
	ui._open_section("Mods")
	await process_frame
	await process_frame
	await RenderingServer.frame_post_draw
	ui.mods_list.select(0)
	ui._on_installed_mod_selected(0)
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(output.path_join("installed.png"))
	var discover = ui.workspace_body.find_child("DiscoverTab", true, false)
	discover.button_pressed = true
	discover.pressed.emit()
	ui._select_modrinth_result(0)
	await process_frame
	await RenderingServer.frame_post_draw
	root.get_texture().get_image().save_png(output.path_join("mod_browser.png"))
	# Match the wider floating window on Quest while keeping the CI display size.
	root.size = Vector2i(1440, 900)
	await process_frame
	for section in ["Menu", "Home", "Instances", "Mods", "Accounts", "Settings"]:
		if section == "Menu":
			ui._return_to_menu()
		else:
			ui._open_section(section)
		await process_frame
		await RenderingServer.frame_post_draw
		var art: Control = ui.ridge_menu if section == "Menu" else ui.landscape
		if not art.get_global_rect().grow(1.0).encloses(root.get_visible_rect()):
			push_error("Uncovered window edge on " + section)
			quit(1)
			return
		root.get_texture().get_image().save_png(output.path_join("wide_" + section.to_lower() + ".png"))
	quit()
