extends Control
## VoxyQuest launcher shell: flat Godot UI backed by the Android/Pojlib runtime.
signal navigation_requested(section: String)
signal launch_requested
signal sign_in_requested
signal install_requested
signal change_instance_requested

const AUTH_POLL_INTERVAL := 0.5
const ACTIVE_AUTH_STATES := ["starting", "waiting_for_user", "exchanging"]
const HOME_CONTENT_NODES := [
	"HeroEyebrow", "HeroTitle", "LibraryEyebrow",
	"InstancePanel", "InstanceEmpty", "InstanceDescription", "ChangeInstance",
	"HomeHelpTitle", "HomeHelpBody"
]

var nav_buttons: Array[Button] = []
var runtime: RefCounted = VoxyQuestRuntimeBridge.new()
const SELECTION_FILE := "user://instance_selection.cfg"
var selection_loaded := false
var saved_selection := ""
var mode_instance := ""
var mode_preferences := ConfigFile.new()
const MODES_FILE := "user://play_modes.cfg"
var selected_name := ""
var play_mode := "vr"
const RENDERERS := [["voxy", "Voxy GLES (automatic)"], ["ltw", "LightThinWrapper (compatibility)"], ["mobileglues", "MobileGlues (compatibility)"]]
var installed_instances: Array = []
var instance_read_error := ""
var signed_in := false
var install_busy := false
var current_section := "Home"

var account_code: Label
var _auth_poll_elapsed := 0.0

var workspace: Panel
var workspace_title: Label
var workspace_subtitle: Label
var workspace_body: VBoxContainer
var library_home: Control
var index_store := preload("res://scripts/library_index.gd").new()
var library_search: LineEdit
var library_favorites: Button
var library_order: OptionButton
var library_grid: VBoxContainer
var library_inspector: VBoxContainer
var library_launch_button: Button

var instance_empty_hint: Label
var instance_list: ItemList
var instance_rename: LineEdit
var instance_rename_button: Button
var instance_remove_button: Button
var instance_status: Label
var instance_notice := ""
var pending_remove_name := ""
var remove_confirm: ConfirmationDialog

var install_name: LineEdit
var install_loader: OptionButton
const BuildPicker = preload("res://scripts/loader_picker.gd")
var create_build: BuildPicker
var edit_build: BuildPicker
var loader_caption: Label
var apply_build: Button
var editing_profile := ""
var install_version: OptionButton
var install_submit: Button
var install_status: Label
var install_timer: Timer
var handled_install_name := ""
var install_feedback := ""

var mods_list: ItemList
var mods_status: Label
var installed_mod_details: Label
var mod_toggle_button: Button
var mod_remove_button: Button
var mod_remove_confirm: ConfirmationDialog
var pending_mod_remove := ""
var displayed_mods: Array = []
var modrinth_search: LineEdit
var modrinth_search_button: Button
var modrinth_sort: OptionButton
var modrinth_category: OptionButton
var installed_mod_search: LineEdit
var installed_mod_sort: OptionButton
var installed_mod_filter: OptionButton
var modrinth_results: VBoxContainer
var modrinth_selected := -1
var modrinth_install_button: Button
var modrinth_status: Label
var modrinth_details: Label
var modrinth_project_button: Button
var modrinth_hits: Array = []
var modrinth_timer: Timer
var last_modrinth_results := ""
var last_modrinth_install_state := ""
var icons := preload("res://scripts/mod_icons.gd").new()
var inventory := preload("res://scripts/mod_inventory.gd").new()

var account_page_title: Label
var account_page_status: Label
var account_page_code: LineEdit
var account_page_action: Button
var account_page_copy: Button
var account_page_cancel: Button

var settings_status: Label
var settings_log_status: Label
var settings_log_export_button: Button
var microphone_status: Label
var renderer_status: Label
var microphone_grant_button: Button

var retry_account: Button
var ridge_menu: TextureRect
var landscape: TextureRect
const Ridge = preload("res://scripts/ridge_menu.gd")

# The scene uses a centered 1536 x 1024 control area. Only the artwork
# and its contrast layer extend into extra space on wider or taller windows.
func _fit_artwork() -> void:
	var extent := get_viewport_rect().size
	var inset := (size - extent) * 0.5
	for layer in [landscape, $Canvas, ridge_menu]:
		layer.position = inset
		layer.size = extent


func _ready() -> void:
	theme = preload("res://scripts/ui_theme.gd").create()
	for caption in [$AccountTitle, $AccountSubtitle]:
		caption.clip_text = true
		caption.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	get_viewport().gui_embed_subwindows = true
	set_process(false)
	for section in ["Home", "Instances", "Mods", "Accounts", "Settings"]:
		var button := get_node(section) as Button
		nav_buttons.append(button)
		button.pressed.connect(_navigate.bind(button))

	mode_preferences.load(MODES_FILE)
	_build_play_mode()
	_build_workspace()
	_build_inline_account_status()
	_build_remove_confirmation()
	_build_install_timer()
	add_child(icons)
	modrinth_timer = Timer.new()
	modrinth_timer.wait_time = 0.5
	modrinth_timer.timeout.connect(_poll_modrinth)
	add_child(modrinth_timer)

	for item in find_children("*", "Button", true, false):
		style_button(item)
	_build_library_home()
	_apply_library_shell()

	_build_ridge_menu()
	_select_nav($Home)
	_set_home_content_visible(false)
	library_home.visible = true
	if has_node("AccountWindow"):
		$AccountWindow.queue_free()
	if runtime.is_available():
		runtime.initialize()
	_refresh_logo()
	_refresh_auth_ui()
	_refresh_instances()

	if OS.get_name() == "Android":
		$Minimize.hide()
		$Close.hide()

	$ChangeInstance.pressed.connect(_open_section.bind("Instances"))
	$Account.pressed.connect(_on_account_pressed)
	$Play.pressed.connect(_on_play_pressed)
	$Close.pressed.connect(func(): get_tree().quit())
	$Minimize.pressed.connect(func(): DisplayServer.window_set_mode(DisplayServer.WINDOW_MODE_MINIMIZED))

func _process(delta: float) -> void:
	_auth_poll_elapsed += delta
	if _auth_poll_elapsed >= AUTH_POLL_INTERVAL:
		_auth_poll_elapsed = 0.0
		_refresh_auth_ui()

func _set_auth_polling(enabled: bool) -> void:
	if is_processing() == enabled:
		return
	_auth_poll_elapsed = 0.0
	set_process(enabled)

func style_box(fill: Color, border: Color, radius := 8) -> StyleBoxFlat:
	var box := StyleBoxFlat.new()
	box.bg_color = fill
	box.border_color = border
	box.set_border_width_all(1)
	box.set_corner_radius_all(mini(radius, 4))
	return box

func style_button(button: Button) -> void:
	if button is OptionButton:
		return
	button.add_theme_stylebox_override("normal", style_box(Color(0, 0, 0, 0), Color(0, 0, 0, 0)))
	button.add_theme_stylebox_override("hover", style_box(Color(0.85, 0.88, 0.86, 0.07), Color(0.8, 0.85, 0.81, 0.22)))
	button.add_theme_stylebox_override("pressed", style_box(Color(0.8, 0.85, 0.82, 0.12), Color(0.8, 0.85, 0.81, 0.35)))
	button.add_theme_stylebox_override("focus", style_box(Color(0, 0, 0, 0), Color(0.85, 0.9, 0.87, 0.8)))
	button.add_theme_color_override("font_color", Color("f1f3eb"))
	if button == $ChangeInstance:
		button.add_theme_stylebox_override("normal", preload("res://scripts/ui_theme.gd").surface(Color("315653"), Color.TRANSPARENT))
		button.add_theme_color_override("font_color", Color("ffebcb"))
	if button == $Play:
		_style_primary_button(button)

func _style_primary_button(button: Button) -> void:
	button.add_theme_stylebox_override("normal", style_box(Color("345d56"), Color.TRANSPARENT))
	button.add_theme_stylebox_override("hover", style_box(Color("466f64"), Color.TRANSPARENT))
	button.add_theme_stylebox_override("pressed", style_box(Color("244842"), Color.TRANSPARENT))
	button.add_theme_color_override("font_color", Color.WHITE)
	button.add_theme_color_override("font_hover_color", Color.WHITE)
	button.add_theme_color_override("font_pressed_color", Color.WHITE)
	button.add_theme_color_override("font_hover_pressed_color", Color.WHITE)
	button.add_theme_color_override("font_focus_color", Color.WHITE)
	for state in ["normal", "hover", "pressed"]:
		var box := button.get_theme_stylebox(state)
		box.content_margin_left = 16
		box.content_margin_right = 16

func _style_danger_button(button: Button) -> void:
	button.add_theme_stylebox_override("normal", style_box(Color(0.24, 0.07, 0.07, 0.72), Color(0.72, 0.31, 0.31, 0.75)))
	button.add_theme_stylebox_override("hover", style_box(Color(0.32, 0.09, 0.09, 0.9), Color(0.88, 0.4, 0.4, 0.95)))
	button.add_theme_color_override("font_color", Color(1.0, 0.83, 0.83, 1))
	button.add_theme_color_override("font_hover_color", Color.WHITE)
	button.add_theme_color_override("font_pressed_color", Color.WHITE)

func _make_button(text: String, callback: Callable, primary := false, danger := false) -> Button:
	var button := Button.new()
	button.text = text
	button.custom_minimum_size = Vector2(150, 48)
	button.add_theme_font_size_override("font_size", 17)
	style_button(button)
	button.add_theme_stylebox_override("normal", preload("res://scripts/ui_theme.gd").surface(Color("123538"), Color("395854")))
	button.add_theme_stylebox_override("hover", preload("res://scripts/ui_theme.gd").surface(Color("264c48"), Color("ada483")))
	button.add_theme_stylebox_override("pressed", preload("res://scripts/ui_theme.gd").surface(Color("315953"), Color("ddbd8c")))
	button.add_theme_color_override("font_color", Color("f7e9d0"))
	button.add_theme_color_override("font_hover_color", Color("fff5e1"))
	button.add_theme_color_override("font_pressed_color", Color("fff5e1"))
	button.add_theme_color_override("font_hover_pressed_color", Color("fff5e1"))
	button.add_theme_color_override("font_focus_color", Color("fff5e1"))
	button.add_theme_color_override("font_disabled_color", Color("97aaa2"))
	if primary:
		_style_primary_button(button)
	if danger:
		_style_danger_button(button)
	button.pressed.connect(callback)
	return button

func _make_label(text: String, font_size := 18, muted := false) -> Label:
	var label := Label.new()
	label.text = text
	label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	label.add_theme_font_size_override("font_size", font_size)
	label.add_theme_color_override(
		"font_color",
		Color("c1cec0") if muted else Color("ffeaca")
	)
	return label

func _build_ridge_menu() -> void:
	$Brand.hide()
	$BrandCaption.hide()
	var back := Button.new()
	back.name = "ReturnToMenu"
	back.position = Vector2(8, 22)
	back.size = Vector2(216, 60)
	back.text = "Main menu"
	back.icon = Ridge._mark("Brand", 32)
	back.add_theme_constant_override("h_separation", 12)
	back.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	back.add_theme_font_size_override("font_size", 21)
	add_child(back)
	style_button(back)
	back.pressed.connect(_return_to_menu)
	landscape = TextureRect.new()
	landscape.name = "Landscape"
	landscape.texture = preload("res://assets/textures/ridge.jpg")
	landscape.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	landscape.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_COVERED
	landscape.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(landscape)
	move_child(landscape, 0)
	ridge_menu = Ridge.new()
	ridge_menu.name = "RidgeMenu"
	add_child(ridge_menu)
	get_viewport().size_changed.connect(_fit_artwork)
	_fit_artwork()
	ridge_menu.connect("navigate", _open_section)
	ridge_menu.connect("launch", _on_play_pressed)
	ridge_menu.connect("mode_changed", _set_mode)
	$Minimize.move_to_front()
	$Close.move_to_front()

func _return_to_menu() -> void:
	_open_section("Home")
	ridge_menu.show()
	$RidgeMenu/Profile.grab_focus()

func _set_mode(index: int) -> void:
	$PlayMode.select(index)
	play_mode = "flat" if index == 1 else "vr"
	if not selected_name.is_empty():
		mode_preferences.set_value("modes", selected_name.uri_encode(), play_mode)
		mode_preferences.save(MODES_FILE)
	_update_play()

func _build_play_mode() -> void:
	var mode := OptionButton.new()
	mode.fit_to_longest_item = false
	mode.name = "PlayMode"
	mode.position = Vector2(14, 833)
	mode.size = Vector2(205, 58)
	mode.add_item("VR")
	mode.add_item("Flatscreen")
	mode.tooltip_text = "Choose VR or flatscreen for the selected instance."
	mode.item_selected.connect(_set_mode)
	add_child(mode)

func _build_workspace() -> void:
	workspace = Panel.new()
	workspace.name = "Workspace"
	workspace.position = Vector2(250, 85)
	workspace.size = Vector2(1266, 918)
	workspace.visible = false
	workspace.clip_contents = true
	workspace.add_theme_stylebox_override("panel", style_box(Color("031f20b8"), Color.TRANSPARENT, 0))
	add_child(workspace)

	var margin := MarginContainer.new()
	for side in ["left", "top", "right", "bottom"]:
		margin.add_theme_constant_override("margin_" + side, 24)
	workspace.add_child(margin)
	margin.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)

	var content := VBoxContainer.new()
	content.add_theme_constant_override("separation", 10)
	margin.add_child(content)

	workspace_title = _make_label("", 36)
	workspace_title.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	content.add_child(workspace_title)
	workspace_subtitle = _make_label("", 17, true)
	workspace_subtitle.custom_minimum_size.y = 20
	content.add_child(workspace_subtitle)

	var scroll := ScrollContainer.new()
	scroll.name = "PageScroll"
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	scroll.vertical_scroll_mode = ScrollContainer.SCROLL_MODE_AUTO
	scroll.follow_focus = true
	scroll.clip_contents = true
	content.add_child(scroll)

	workspace_body = VBoxContainer.new()
	workspace_body.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	workspace_body.size_flags_vertical = Control.SIZE_SHRINK_BEGIN
	workspace_body.add_theme_constant_override("separation", 16)
	scroll.add_child(workspace_body)

func _build_inline_account_status() -> void:
	account_code = Label.new()
	account_code.name = "AccountCode"
	account_code.visible = false
	account_code.position = Vector2(18, 661)
	account_code.size = Vector2(200, 40)
	account_code.mouse_filter = Control.MOUSE_FILTER_IGNORE
	account_code.add_theme_font_size_override("font_size", 15)
	account_code.add_theme_color_override("font_color", Color(0.95, 0.97, 0.94, 1))
	add_child(account_code)


func _apply_library_shell() -> void:
	$Canvas.color = Color("00191b89")
	$NavigationLabel.hide()
	$SidebarFooter.hide()
	$QuickEmpty.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	$QuickEmpty.add_theme_font_size_override("font_size", 15)
	$QuickEmpty.clip_text = true
	$QuickEmpty.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	$Sidebar.color = Color("051d1fec")
	$SidebarRule.color = Color("041f21bf")
	$HeaderRule.color = Color("dfc79a55")
	$Brand.text = "VOXYQUEST"
	$Brand.add_theme_color_override("font_color", Color("ffebcd"))
	$BrandCaption.text = "MINECRAFT LAUNCHER  ·  QUEST"
	$BrandCaption.add_theme_color_override("font_color", Color("ddc7a4"))
	$AccountPanel.add_theme_stylebox_override("panel", style_box(Color("102e30dd"), Color("57706a")))
	$AccountTitle.add_theme_color_override("font_color", Color("ffebcd"))
	$AccountSubtitle.add_theme_color_override("font_color", Color("c7d4c7"))
	$Playbar.color = Color("041f21bf")
	$PlaybarRule.color = Color("dfc79a55")
	$PlaybarCaption.add_theme_color_override("font_color", Color("ddc7a4"))
	$QuickEmpty.add_theme_color_override("font_color", Color("ffebcd"))
	$HomeText.text = "Library"
	$InstancesText.text = "Manage"
	for button in nav_buttons:
		var caption := get_node(str(button.name) + "Text") as Label
		caption.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
		caption.add_theme_font_size_override("font_size", 16)
		var mark := get_node(str(button.name) + "Icon") as TextureRect
		mark.texture = Ridge._mark("Instances" if button == $Home else ("Create" if button == $Instances else str(button.name)), 32)
		caption.add_theme_color_override("font_color", Color("ffebcd"))
		(get_node(str(button.name) + "Icon") as TextureRect).modulate = Color("ffeaca")
	$Play.text = "Play"
	$Play.icon = Ridge._mark("Play", 32)
	$Play.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	$Play.add_theme_constant_override("h_separation", 14)

func _build_library_home() -> void:
	library_home = HBoxContainer.new()
	library_home.name = "LibraryHome"
	library_home.position = Vector2(250, 85)
	library_home.size = Vector2(1266, 918)
	library_home.add_theme_constant_override("separation", 0)
	add_child(library_home)
	var area := PanelContainer.new()
	area.custom_minimum_size.x = 800
	area.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	area.add_theme_stylebox_override("panel", style_box(Color("052323bd"), Color.TRANSPARENT, 0))
	library_home.add_child(area)
	var main_margin := MarginContainer.new()
	main_margin.add_theme_constant_override("margin_left", 34)
	main_margin.add_theme_constant_override("margin_top", 28)
	main_margin.add_theme_constant_override("margin_right", 34)
	main_margin.add_theme_constant_override("margin_bottom", 18)
	area.add_child(main_margin)
	var content := VBoxContainer.new()
	content.add_theme_constant_override("separation", 18)
	main_margin.add_child(content)
	var tools := HBoxContainer.new()
	tools.add_theme_constant_override("separation", 10)
	content.add_child(tools)
	library_search = LineEdit.new()
	library_search.placeholder_text = "Search name, loader or version"
	library_search.clear_button_enabled = true
	library_search.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	library_search.text_changed.connect(func(_value: String): _refresh_tiles())
	tools.add_child(library_search)
	library_order = OptionButton.new()
	for label in ["Default", "Name A–Z", "Recent"]:
		library_order.add_item(label)
	library_order.item_selected.connect(func(_value: int): _refresh_tiles())
	tools.add_child(library_order)
	library_favorites = _make_button("☆ Favorites", _refresh_tiles)
	library_favorites.toggle_mode = true
	tools.add_child(library_favorites)
	var scroll := ScrollContainer.new()
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	content.add_child(scroll)
	library_grid = VBoxContainer.new()
	library_grid.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	library_grid.add_theme_constant_override("separation", 26)
	scroll.add_child(library_grid)
	var sidebar := PanelContainer.new()
	sidebar.custom_minimum_size.x = 426
	sidebar.add_theme_stylebox_override("panel", style_box(Color("0a2829ee"), Color("607167"), 0))
	library_home.add_child(sidebar)
	var side_margin := MarginContainer.new()
	for side in ["left", "right"]:
		side_margin.add_theme_constant_override("margin_" + side, 25)
	side_margin.add_theme_constant_override("margin_top", 28)
	side_margin.add_theme_constant_override("margin_bottom", 20)
	sidebar.add_child(side_margin)
	library_inspector = VBoxContainer.new()
	library_inspector.add_theme_constant_override("separation", 9)
	var inspector_scroll := ScrollContainer.new()
	inspector_scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	inspector_scroll.follow_focus = true
	side_margin.add_child(inspector_scroll)
	library_inspector.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	inspector_scroll.add_child(library_inspector)
	library_home.visible = false

var cover_cache := {}
var pending_cover := false

func _cover_texture(title: String) -> Texture2D:
	var instance: Dictionary = index_store.by_name.get(title, {})
	var path := str(instance.get("cover", ""))
	if not path.is_empty():
		if cover_cache.has(path):
			return cover_cache[path]
		var picture := Image.load_from_file(path)
		if picture != null and not picture.is_empty():
			var texture := ImageTexture.create_from_image(picture)
			if cover_cache.size() >= 24:
				cover_cache.erase(cover_cache.keys()[0])
			cover_cache[path] = texture
			return texture
	# Use regions of one shared texture until the player picks a personal cover.
	var views := [
		Rect2(834, 0, 672, 378), Rect2(1072, 160, 592, 333),
		Rect2(850, 469, 784, 441), Rect2(502, 130, 800, 450)
	]
	var region := AtlasTexture.new()
	region.atlas = preload("res://assets/textures/ridge.jpg")
	var slot := int(index_store.slots.get(title, 0))
	region.region = views[slot % views.size()]
	return region

func _library_icon(title: String, _version: String, large := false) -> PanelContainer:
	var tile := PanelContainer.new()
	tile.custom_minimum_size = Vector2(362, 204) if large else Vector2(340, 190)
	var edge := Color("f5d299") if title == selected_name else Color.TRANSPARENT
	var frame := style_box(Color.TRANSPARENT, edge, 0)
	frame.set_border_width_all(3)
	tile.add_theme_stylebox_override("panel", frame)
	var cover := TextureRect.new()
	cover.texture = _cover_texture(title)
	cover.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_COVERED
	cover.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	cover.mouse_filter = Control.MOUSE_FILTER_IGNORE
	tile.add_child(cover)
	return tile

func _edit_cover(reset: bool) -> void:
	if install_busy or selected_name.is_empty():
		return
	if not runtime.has_method("edit_instance_cover") or not runtime.edit_instance_cover(selected_name, reset):
		_show_message("Instance image", "Image selection requires the Quest build and an idle instance.")
		return
	pending_cover = not reset
	if reset:
		cover_cache.clear()
		_refresh_instances()

func _library_editor() -> void:
	var images := HBoxContainer.new()
	images.add_theme_constant_override("separation", 10)
	library_inspector.add_child(images)
	var choose := _make_button("Change image", _edit_cover.bind(false))
	choose.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	images.add_child(choose)
	var reset := _make_button("Reset", _edit_cover.bind(true))
	reset.disabled = str(_selected_instance().get("cover", "")).is_empty()
	images.add_child(reset)
	library_inspector.add_child(_make_button("Import world ZIP", _import_world))
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 10)
	library_inspector.add_child(row)
	var field := LineEdit.new()
	field.name = "CoverName"
	field.text = selected_name
	field.max_length = 48
	field.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	field.placeholder_text = "Instance name"
	row.add_child(field)
	var rename := _make_button("Rename", func(): _rename_instance_to(field.text))
	rename.custom_minimum_size.x = 116
	row.add_child(rename)
	field.text_submitted.connect(_rename_instance_to)
	if not instance_notice.is_empty() and not instance_notice.begins_with("Selected "):
		library_inspector.add_child(_make_label(instance_notice, 15, true))

func _library_section(heading: String, profiles: Array) -> void:
	if profiles.is_empty():
		return
	var line := HBoxContainer.new()
	line.add_theme_constant_override("separation", 16)
	library_grid.add_child(line)
	var caption := _make_label(heading, 32)
	caption.custom_minimum_size.x = 320
	caption.autowrap_mode = TextServer.AUTOWRAP_OFF
	caption.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	line.add_child(caption)
	var separator := HSeparator.new()
	separator.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	line.add_child(separator)
	var cards := GridContainer.new()
	cards.columns = 2
	cards.add_theme_constant_override("h_separation", 24)
	cards.add_theme_constant_override("v_separation", 22)
	library_grid.add_child(cards)
	for instance in profiles:
		var name := str(instance.get("name", "Unnamed instance"))
		var version := str(instance.get("version", ""))
		var card := VBoxContainer.new()
		card.custom_minimum_size.x = 340
		card.add_theme_constant_override("separation", 7)
		cards.add_child(card)
		var icon_row := CenterContainer.new()
		icon_row.custom_minimum_size.y = 188
		var icon := _library_icon(name, version)
		icon.mouse_default_cursor_shape = Control.CURSOR_POINTING_HAND
		icon.gui_input.connect(func(event: InputEvent):
			if event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT and event.pressed:
				_select_library_instance(name)
		)
		icon_row.add_child(icon)
		card.add_child(icon_row)
		var select := _make_button(("★  " if index_store.favorite(name) else "") + name, _select_library_instance.bind(name))
		select.custom_minimum_size = Vector2(190, 48)
		select.tooltip_text = "%s\nMinecraft %s" % [name, version]
		select.clip_text = true
		select.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
		if name == selected_name:
			_style_primary_button(select)
		card.add_child(select)
		var version_label := _make_label(_loader_label(instance) + "  ·  " + version, 17, true)
		version_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
		card.add_child(version_label)

func _toggle_favorite() -> void:
	if not selected_name.is_empty():
		index_store.toggle(selected_name)
		_refresh_library_home()

func _select_library_instance(name: String) -> void:
	instance_notice = ""
	selected_name = name
	_refresh_instances()

func _refresh_library_home() -> void:
	_refresh_tiles()
	_refresh_inspector()

func _refresh_tiles() -> void:
	if not is_instance_valid(library_grid):
		return
	for child in library_grid.get_children():
		library_grid.remove_child(child)
		child.queue_free()
	var ready: Array = []
	var repair: Array = []
	var entries := index_store.visible_entries(library_search.text, library_favorites.button_pressed, library_order.selected)
	for instance in entries:
		if bool(instance.get("installed", false)):
			ready.append(instance)
		else:
			repair.append(instance)
	_library_section("Your instances", ready)
	_library_section("Needs repair", repair)
	if installed_instances.is_empty():
		library_grid.add_child(_make_label("Create your first instance", 32))
		library_grid.add_child(_make_label("Add a Minecraft version to start building your library.", 17, true))
		var add_instance := _make_button("+  Add instance", _open_section.bind("Instances"), true)
		add_instance.custom_minimum_size.x = 220
		add_instance.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
		library_grid.add_child(add_instance)
	elif entries.is_empty():
		library_grid.add_child(_make_label("No matches. Clear the search or turn off Favorites.", 20, true))

func _refresh_inspector() -> void:
	if not is_instance_valid(library_inspector):
		return
	for child in library_inspector.get_children():
		library_inspector.remove_child(child)
		child.queue_free()
	var selected := _selected_instance()
	if selected.is_empty():
		library_inspector.add_child(_make_label("Instance details", 26))
		library_inspector.add_child(_make_label("Select a cover to rename an instance, change its image or play.", 18, true))
		library_launch_button = null
		return
	var preview := CenterContainer.new()
	preview.custom_minimum_size.y = 125
	library_inspector.add_child(preview)
	preview.add_child(_library_icon(selected_name, str(selected.get("version", "")), true))
	var title := _make_label(selected_name, 23)
	title.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	title.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	library_inspector.add_child(title)
	var detail := _make_label("Minecraft %s · %s %s" % [str(selected.get("version", "")), _loader_label(selected), str(selected.get("loader_build", ""))], 16, true)
	detail.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	library_inspector.add_child(detail)
	_library_editor()
	library_inspector.add_child(HSeparator.new())
	var favorite := _make_button("★  Remove favorite" if index_store.favorite(selected_name) else "☆  Add favorite", _toggle_favorite)
	library_inspector.add_child(favorite)
	var launch := _make_button("▷   Launch selected", _on_play_pressed, true)
	launch.disabled = $Play.disabled
	library_launch_button = launch
	library_inspector.add_child(launch)

	library_inspector.add_child(HSeparator.new())
	var manage := _make_button("▤   Edit instance", _open_section.bind("Instances"))
	manage.disabled = selected.is_empty()
	library_inspector.add_child(manage)
	var mods := _make_button("◇   Browse mods", _open_section.bind("Mods"))
	mods.disabled = selected.is_empty()
	library_inspector.add_child(mods)
	var fix := _make_button("↻   Repair instance", _repair_selected_instance)
	fix.disabled = selected.is_empty() or install_busy
	library_inspector.add_child(fix)
	var remove := _make_button("✕   Remove instance", _request_remove_selected)
	remove.disabled = selected.is_empty() or install_busy
	library_inspector.add_child(remove)
	library_inspector.add_spacer(false)
	library_inspector.add_child(_make_label("%d saved instance(s)" % installed_instances.size(), 13, true))

func _build_remove_confirmation() -> void:
	remove_confirm = ConfirmationDialog.new()
	remove_confirm.title = "Remove instance"
	remove_confirm.dialog_text = "Remove this instance and its VoxyQuest game files?"
	remove_confirm.ok_button_text = "Remove"
	remove_confirm.confirmed.connect(_confirm_remove_instance)
	add_child(remove_confirm)

func _build_install_timer() -> void:
	install_timer = Timer.new()
	install_timer.wait_time = 0.5
	install_timer.one_shot = false
	install_timer.timeout.connect(_poll_install)
	add_child(install_timer)

func _clear_workspace() -> void:
	(workspace_body.get_parent() as ScrollContainer).scroll_vertical = 0
	for child in workspace_body.get_children():
		workspace_body.remove_child(child)
		child.queue_free()
	instance_empty_hint = null
	instance_list = null
	instance_rename = null
	instance_rename_button = null
	instance_remove_button = null
	instance_status = null
	install_name = null
	install_version = null
	create_build = null
	edit_build = null
	editing_profile = ""
	install_submit = null
	install_status = null
	mods_list = null
	mods_status = null
	mod_toggle_button = null
	mod_remove_button = null
	installed_mod_filter = null
	pending_mod_remove = ""
	displayed_mods.clear()
	modrinth_search = null
	modrinth_search_button = null
	modrinth_sort = null
	modrinth_category = null
	installed_mod_search = null
	installed_mod_sort = null
	modrinth_results = null
	modrinth_install_button = null
	modrinth_status = null
	modrinth_details = null
	modrinth_project_button = null
	installed_mod_details = null
	account_page_title = null
	account_page_status = null
	account_page_code = null
	account_page_action = null
	account_page_copy = null
	account_page_cancel = null
	settings_status = null
	settings_log_status = null
	settings_log_export_button = null
	microphone_status = null
	microphone_grant_button = null

func _set_home_content_visible(visible: bool) -> void:
	for node_name in HOME_CONTENT_NODES:
		var node := get_node_or_null(node_name)
		if node is CanvasItem:
			node.visible = visible

func _select_nav(button: Button) -> void:
	for item in nav_buttons:
		var selected := item == button
		item.add_theme_stylebox_override("normal", style_box(
			Color("ffdeb21c") if selected else Color.TRANSPARENT,
			Color.TRANSPARENT
		))
		var active_box := item.get_theme_stylebox("normal") as StyleBoxFlat
		active_box.border_width_left = 3 if selected else 0
		active_box.border_color = Color("ebce99") if selected else Color.TRANSPARENT
		var caption := get_node(str(item.name) + "Text") as Label
		caption.add_theme_color_override("font_color", Color("ffe1ae") if selected else Color("c9d6c8"))
		var icon := get_node(str(item.name) + "Icon") as TextureRect
		icon.modulate = Color("ffe1ae") if selected else Color("c9d6c8")

func _navigate(button: Button) -> void:
	_open_section(str(button.name))

func _open_section(section: String) -> void:
	ridge_menu.hide()
	if is_instance_valid(modrinth_timer) and section != "Mods":
		modrinth_timer.stop()
		icons.queue.clear()
	var nav_button := get_node_or_null(section)
	if nav_button is Button and nav_button in nav_buttons:
		_select_nav(nav_button)
	current_section = section
	$PageTitle.text = "Overview" if section == "Home" else section
	$PageTitle.visible = false
	navigation_requested.emit(section)
	if section == "Home":
		workspace.visible = false
		_set_home_content_visible(false)
		library_home.visible = true
		_refresh_instances()
		return

	_set_home_content_visible(false)
	library_home.visible = false
	workspace.visible = true
	match section:
		"Instances":
			_render_instances_page()
		"Mods":
			_render_mods_page()
		"Accounts":
			_render_accounts_page()
		"Settings":
			_render_settings_page()
		_:
			workspace_title.text = section
			workspace_subtitle.text = ""
			_clear_workspace()

func _show_message(heading: String, message: String) -> void:
	$ActionDialog.title = heading
	$ActionDialog.dialog_text = message
	$ActionDialog.popup_centered()

func _on_play_pressed() -> void:
	if $Play.disabled:
		return
	var launched: bool = runtime.launch_minecraft_flat(selected_name) if play_mode == "flat" else runtime.launch_minecraft_vr(selected_name)
	if launched:
		index_store.launched(selected_name)
	else:
		_show_message("Could not start Minecraft", "Check your sign-in and installed instance, then try again.")

func _set_account_code(code: String) -> void:
	var show_code := not code.is_empty()
	account_code.visible = show_code
	account_code.text = "Code: %s" % code if show_code else ""


func _on_account_pressed() -> void:
	_open_section("Accounts")
	var auth: Dictionary = runtime.get_microsoft_login_snapshot()
	if bool(auth.get("signed_in", false)):
		return
	if not runtime.is_available():
		$AccountSubtitle.text = "Android build required"
		return
	if not bool(auth.get("configured", false)):
		$AccountSubtitle.text = "Microsoft login not configured"
		return
	var state := str(auth.get("state", "idle"))
	if state in ACTIVE_AUTH_STATES:
		return
	if not runtime.start_microsoft_login():
		$AccountSubtitle.text = "Could not start Microsoft sign-in"
	_refresh_auth_ui()

func _refresh_auth_ui() -> void:
	var auth: Dictionary = runtime.get_microsoft_login_snapshot()
	var state := str(auth.get("state", "unavailable"))
	var code := str(auth.get("device_code", ""))
	var is_signed_in := bool(auth.get("signed_in", false))

	_sync_account(auth)
	_set_auth_polling(state in ACTIVE_AUTH_STATES)
	_set_account_code(code if state == "waiting_for_user" and not code.is_empty() else "")

	if not is_signed_in:
		if not runtime.is_available():
			$AccountSubtitle.text = "Android build required"
		elif not bool(auth.get("configured", false)):
			$AccountSubtitle.text = "Microsoft login not configured"
		elif state == "starting":
			$AccountSubtitle.text = "Getting Microsoft code..."
		elif state == "waiting_for_user":
			$AccountSubtitle.text = "Code ready — open Accounts"
		elif state == "exchanging":
			$AccountSubtitle.text = "Finishing Microsoft sign-in..."
		elif state == "error":
			$AccountSubtitle.text = "Sign-in failed — tap to retry"
		else:
			$AccountSubtitle.text = "Sign in with Microsoft"

	_refresh_account_page_fields(auth)

func _sync_account(auth: Dictionary) -> void:
	signed_in = bool(auth.get("signed_in", false))
	_update_play()
	$AccountTitle.text = str(auth.get("profile_name", "")) if signed_in else "Not Signed In"
	$AccountSubtitle.text = "Microsoft account" if signed_in else "Sign in with Microsoft"
	if signed_in:
		_set_account_code("")

func _initial_selection(previous: String, cleared: bool) -> String:
	if cleared:
		return ""
	var candidate := ""
	var ready_count := 0
	for entry in installed_instances:
		var title := str(entry.get("name", ""))
		if title.is_empty() or not bool(entry.get("installed", false)):
			continue
		if title == previous:
			return title
		candidate = title
		ready_count += 1
	return candidate if ready_count == 1 else ""

func _remember_selection() -> void:
	var config := ConfigFile.new()
	config.set_value("library", "selected", selected_name)
	if config.save(SELECTION_FILE) == OK:
		saved_selection = selected_name

func _refresh_instances() -> void:
	var snapshot: Dictionary = runtime.get_instance_snapshot()
	instance_read_error = str(snapshot.get("error", ""))
	if not bool(snapshot.get("available", false)):
		instance_read_error = "Instances need the Android runtime. Open an APK with the VoxyQuest bridge included."
	installed_instances = snapshot.get("instances", [])
	index_store.update(installed_instances)
	if bool(snapshot.get("available", false)) and instance_read_error.is_empty():
		if not selection_loaded and not installed_instances.is_empty():
			var config := ConfigFile.new()
			var known := config.load(SELECTION_FILE) == OK and config.has_section_key("library", "selected")
			saved_selection = str(config.get_value("library", "selected", ""))
			if selected_name.is_empty():
				selected_name = _initial_selection(saved_selection, known and saved_selection.is_empty())
			selection_loaded = true
		if not selected_name.is_empty() and not _has_instance(selected_name):
			selected_name = ""
		if not selected_name.is_empty() and selected_name != saved_selection:
			_remember_selection()
		if mode_instance != selected_name:
			mode_instance = selected_name
			if not selected_name.is_empty():
				var preferred := str(mode_preferences.get_value("modes", selected_name.uri_encode(), "vr"))
				play_mode = "flat" if preferred == "flat" else "vr"
				$PlayMode.select(1 if play_mode == "flat" else 0)

	if not bool(snapshot.get("available", false)):
		$InstanceEmpty.text = "No instances available"
		$InstanceDescription.text = "Install Minecraft in the Android launcher to get started."
	elif not str(snapshot.get("error", "")).is_empty():
		$InstanceEmpty.text = "Could not load instances"
		$InstanceDescription.text = "Your saved profiles could not be read. Try refreshing."
	elif installed_instances.is_empty():
		$InstanceEmpty.text = "No instances installed"
		$InstanceDescription.text = "Open Instances to install Minecraft with Fabric and Vivecraft."
	elif selected_name.is_empty():
		$InstanceEmpty.text = "%d saved instance(s)" % installed_instances.size()
		$InstanceDescription.text = "Open Instances and choose which one you want to play."
	else:
		var selected := _selected_instance()
		$InstanceEmpty.text = selected_name
		$InstanceDescription.text = "Minecraft %s · %s" % [str(selected.get("version", "")), _loader_label(selected)]

	_update_play()
	_populate_instance_list()
	if current_section == "Home":
		_refresh_library_home()

func _has_instance(name: String) -> bool:
	for instance in installed_instances:
		if str(instance.get("name", "")) == name:
			return true
	return false

func _loader_label(instance: Dictionary) -> String:
	return "NeoForge" if str(instance.get("loader", "fabric")).to_lower() == "neoforge" else "Fabric"

func _selected_instance() -> Dictionary:
	for instance in installed_instances:
		if str(instance.get("name", "")) == selected_name:
			return instance
	return {}

func _renderer_note(selected: Dictionary) -> String:
	if selected.is_empty() or not runtime.has_method("profile_renderer"):
		return ""
	var driver := str(runtime.call("profile_renderer", str(selected.get("loader", "fabric")), str(selected.get("version", ""))))
	var label := str({"voxy": "Voxy GLES", "ltw": "LightThinWrapper", "mobileglues": "MobileGlues"}.get(driver, ""))
	if label.is_empty():
		return ""
	if driver != "voxy" and runtime.get_renderer() == "voxy":
		return "%s · Voxy GLES unavailable for this version" % label
	return "Renderer · %s" % label

func _update_play() -> void:
	var selected := _selected_instance()
	var vr_unavailable: bool = play_mode == "vr" and str(selected.get("loader", "fabric")) == "neoforge" and not runtime.get_neoforge_vr_versions().has(str(selected.get("version", "")))
	$Play.disabled = not (signed_in and not install_busy and bool(selected.get("installed", false))) or vr_unavailable
	$Play.modulate = Color.WHITE
	$Play.tooltip_text = "A matching Quest OpenXR Vivecraft build is needed for this NeoForge version. Choose Flatscreen." if vr_unavailable else ("Sign in and select a fully installed instance to play." if $Play.disabled else "Play Minecraft (%s)" % ("Flatscreen" if play_mode == "flat" else "VR"))
	$PlaybarCaption.text = "SELECT FLATSCREEN" if vr_unavailable else ("INSTALLING" if install_busy else ("SIGN IN TO PLAY" if not signed_in else ("CHOOSE AN INSTANCE" if selected.is_empty() else ("REPAIR REQUIRED" if not bool(selected.get("installed", false)) else "READY TO PLAY"))))
	$QuickEmpty.text = "No version selected" if selected.is_empty() else "Minecraft %s · %s" % [str(selected.get("version", "")), "Flatscreen" if play_mode == "flat" else "VR"]
	if is_instance_valid(library_launch_button):
		library_launch_button.disabled = $Play.disabled
	if is_instance_valid(ridge_menu):
		var detail := "Open Instances to install Minecraft" if installed_instances.is_empty() else "Select a saved instance"
		if not selected.is_empty():
			detail = "%s %s  ·  Minecraft %s" % [_loader_label(selected), str(selected.get("loader_build", "")), str(selected.get("version", ""))]
		ridge_menu.call("sync", selected_name, detail, $PlaybarCaption.text, $Play, play_mode, _renderer_note(selected))

func _page_card(parent: Control, heading: String, description := "") -> VBoxContainer:
	var panel := PanelContainer.new()
	panel.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	panel.add_theme_stylebox_override("panel", preload("res://scripts/ui_theme.gd").surface(Color("092627e8"), Color("59706975")))
	parent.add_child(panel)
	var body := VBoxContainer.new()
	body.add_theme_constant_override("separation", 12)
	panel.add_child(body)
	var title := _make_label(heading, 22)
	title.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	body.add_child(title)
	if not description.is_empty():
		body.add_child(_make_label(description, 16, true))
	return body

func _field(parent: Control, caption: String, control: Control) -> void:
	var field := VBoxContainer.new()
	field.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	field.add_theme_constant_override("separation", 8)
	parent.add_child(field)
	field.add_child(_make_label(caption, 15, true))
	control.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	field.add_child(control)

func _detail_row(parent: Control, caption: String, value: String) -> void:
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 24)
	parent.add_child(row)
	var label := _make_label(caption, 17, true)
	label.custom_minimum_size.x = 260
	row.add_child(label)
	var detail := _make_label(value, 17)
	detail.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	row.add_child(detail)

func _render_instances_page() -> void:
	_clear_workspace()
	workspace_title.text = "Manage instances"
	workspace_subtitle.text = "Create a Fabric or NeoForge instance, or choose one to edit."
	_refresh_instances()

	var top_actions := HBoxContainer.new()
	top_actions.add_theme_constant_override("separation", 12)
	workspace_body.add_child(top_actions)
	top_actions.add_child(_make_button("+  Add instance", func():
		if is_instance_valid(install_name):
			install_name.grab_focus()
	, true))
	top_actions.add_child(_make_button("Refresh library", _refresh_instances_page))

	var columns := HBoxContainer.new()
	columns.add_theme_constant_override("separation", 24)
	workspace_body.add_child(columns)
	var library := _page_card(columns, "Your instances", "Select a tile to manage or launch that Minecraft version.")
	library.custom_minimum_size.x = 634
	library.add_theme_constant_override("separation", 12)
	loader_caption = _make_label("Choose an instance to change its loader.", 17)
	library.add_child(loader_caption)
	var builds := HBoxContainer.new()
	library.add_child(builds)
	edit_build = BuildPicker.new()
	edit_build.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	builds.add_child(edit_build)
	apply_build = _make_button("Apply build", _apply_loader_build)
	builds.add_child(apply_build)
	library.add_child(_make_label("Auto checks daily at launch. Pick a build to pin it. Mods may require a specific version.", 15, true))
	var tools := VBoxContainer.new()
	tools.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	tools.add_theme_constant_override("separation", 16)
	columns.add_child(tools)
	var editor := _page_card(tools, "Selected instance", "Edit your profile or repair its runtime.")
	instance_empty_hint = _make_label("No instances yet. Install one below.", 16, true)
	library.add_child(instance_empty_hint)

	instance_list = ItemList.new()
	instance_list.custom_minimum_size = Vector2(0, 346)
	instance_list.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	instance_list.size_flags_vertical = Control.SIZE_SHRINK_BEGIN
	instance_list.mouse_filter = Control.MOUSE_FILTER_STOP
	instance_list.focus_mode = Control.FOCUS_ALL
	instance_list.add_theme_font_size_override("font_size", 15)
	instance_list.icon_mode = ItemList.ICON_MODE_TOP
	instance_list.fixed_icon_size = Vector2i(156, 88)
	instance_list.fixed_column_width = 176
	instance_list.max_columns = 3
	instance_list.same_column_width = true
	instance_list.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	instance_list.add_theme_stylebox_override("panel", style_box(Color("123538"), Color("486564")))
	instance_list.item_selected.connect(_on_instance_selected)
	library.add_child(instance_list)

	var edit_row := HBoxContainer.new()
	edit_row.add_theme_constant_override("separation", 8)
	editor.add_child(edit_row)
	instance_rename = LineEdit.new()
	instance_rename.placeholder_text = "Select an instance to rename"
	instance_rename.max_length = 48
	instance_rename.custom_minimum_size = Vector2(300, 46)
	instance_rename.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	instance_rename.add_theme_font_size_override("font_size", 17)
	_field(editor, "Instance name", instance_rename)
	editor.move_child(edit_row, editor.get_child_count() - 1)
	instance_rename_button = _make_button("Rename", _rename_selected_instance, true)
	instance_rename_button.custom_minimum_size.x = 125
	instance_rename_button.size_flags_vertical = Control.SIZE_SHRINK_END
	edit_row.add_child(instance_rename_button)
	instance_remove_button = _make_button("Remove", _request_remove_selected, false, true)
	instance_remove_button.custom_minimum_size.x = 125
	instance_remove_button.size_flags_vertical = Control.SIZE_SHRINK_END
	edit_row.add_child(instance_remove_button)
	var refresh := _make_button("Refresh", _refresh_instances_page)
	refresh.custom_minimum_size.x = 125
	refresh.size_flags_vertical = Control.SIZE_SHRINK_END
	edit_row.add_child(refresh)

	var action_row := VBoxContainer.new()
	action_row.add_theme_constant_override("separation", 8)
	editor.add_child(action_row)
	var repair := _make_button("Repair / resume selected", _repair_selected_instance)
	repair.custom_minimum_size.x = 260
	action_row.add_child(repair)
	instance_status = _make_label(instance_notice, 15, true)
	instance_status.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	instance_status.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	action_row.add_child(instance_status)

	var installer := _page_card(tools, "Create an instance", "Choose Fabric or NeoForge. VR availability follows the packaged OpenXR build for each version.")

	var install_row := VBoxContainer.new()
	install_row.add_theme_constant_override("separation", 8)
	installer.add_child(install_row)
	install_name = LineEdit.new()
	install_name.placeholder_text = "Optional — automatic name"
	install_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	install_name.max_length = 48
	install_name.custom_minimum_size = Vector2(260, 46)
	install_name.add_theme_font_size_override("font_size", 17)
	_field(install_row, "New instance name", install_name)
	install_loader = OptionButton.new()
	install_loader.custom_minimum_size = Vector2(250, 46)
	install_loader.add_theme_font_size_override("font_size", 17)
	install_loader.add_item("Fabric")
	install_loader.add_item("NeoForge")
	install_loader.item_selected.connect(_on_install_loader_selected)
	_field(install_row, "Mod loader", install_loader)
	install_version = OptionButton.new()
	install_version.custom_minimum_size = Vector2(250, 46)
	install_version.add_theme_font_size_override("font_size", 17)
	_field(install_row, "Minecraft version", install_version)
	create_build = BuildPicker.new()
	_field(install_row, "Loader build", create_build)
	install_version.item_selected.connect(func(_index: int): _refresh_create_build())
	_on_install_loader_selected(0)
	install_submit = _make_button("Install", _start_install, true)
	install_submit.action_mode = BaseButton.ACTION_MODE_BUTTON_PRESS
	install_submit.custom_minimum_size = Vector2(170, 46)
	install_submit.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	install_submit.size_flags_vertical = Control.SIZE_SHRINK_END
	install_row.add_child(install_submit)

	install_status = _make_label("", 15, true)
	install_status.custom_minimum_size.y = 22
	installer.add_child(install_status)
	_populate_instance_list()
	_poll_install()

func _on_install_loader_selected(index: int) -> void:
	if not is_instance_valid(install_version):
		return
	install_version.clear()
	var versions: Array = runtime.get_neoforge_versions() if index == 1 else runtime.get_install_versions()
	for version in versions:
		install_version.add_item(str(version))
	if install_version.item_count > 0:
		install_version.select(0)
	_refresh_create_build()

func _populate_instance_list() -> void:
	if not is_instance_valid(instance_list):
		return
	instance_list.clear()
	if is_instance_valid(instance_empty_hint):
		instance_empty_hint.visible = installed_instances.is_empty() or not instance_read_error.is_empty()
		instance_empty_hint.text = instance_read_error if not instance_read_error.is_empty() else "No instances installed yet. Choose a Minecraft version below and install one."
	instance_list.visible = true
	var selected_index := -1
	for index in range(installed_instances.size()):
		var instance: Dictionary = installed_instances[index]
		var name := str(instance.get("name", "Unnamed instance"))
		var version := str(instance.get("version", "Unknown"))
		var readiness := "Ready" if bool(instance.get("installed", false)) else "Needs repair"
		instance_list.add_item("%s\n%s · %s" % [name, version, readiness], _cover_texture(name))
		instance_list.set_item_tooltip(index, "%s\nMinecraft %s — %s" % [name, version, readiness])
		if name == selected_name:
			selected_index = index
	if selected_index >= 0:
		instance_list.select(selected_index)
	_update_instance_editor_state()

func _update_instance_editor_state() -> void:
	if not is_instance_valid(instance_rename) or not is_instance_valid(apply_build):
		return
	var has_selection := not selected_name.is_empty() and _has_instance(selected_name)
	instance_rename.editable = has_selection and not install_busy
	instance_rename.text = selected_name if has_selection else ""
	instance_rename_button.disabled = not has_selection or install_busy
	instance_remove_button.disabled = not has_selection or install_busy
	var selected := _selected_instance()
	apply_build.disabled = not has_selection or install_busy or not bool(selected.get("installed", false))
	edit_build.disabled = apply_build.disabled
	if editing_profile != selected_name:
		editing_profile = selected_name
		loader_caption.text = ("%s  ·  %s %s" % [selected_name, _loader_label(selected), str(selected.get("loader_build", ""))]) if has_selection else "Choose an instance"
		edit_build.populate(runtime, str(selected.get("loader", "fabric")), str(selected.get("version", "")), str(selected.get("loader_policy", "auto")))

func _on_instance_selected(index: int) -> void:
	if index < 0 or index >= installed_instances.size():
		return
	selected_name = str(installed_instances[index].get("name", ""))
	instance_notice = "Selected %s" % selected_name
	if is_instance_valid(instance_status):
		instance_status.text = instance_notice
	_update_instance_editor_state()
	_refresh_instances()

func _refresh_instances_page() -> void:
	_refresh_instances()
	instance_notice = "Instance list refreshed."
	if is_instance_valid(instance_status):
		instance_status.text = instance_notice

func _rename_selected_instance() -> void:
	if selected_name.is_empty() or not is_instance_valid(instance_rename):
		return
	_rename_instance_to(instance_rename.text)

func _rename_instance_to(value: String) -> void:
	if selected_name.is_empty() or install_busy:
		return
	var new_name := value.strip_edges()
	if new_name.is_empty():
		instance_notice = "Enter a new instance name."
		if current_section == "Home":
			_show_message("Rename instance", instance_notice)
		else:
			instance_status.text = instance_notice
		return
	if new_name == selected_name:
		instance_notice = "That is already the instance name."
		if current_section == "Home":
			_show_message("Rename instance", instance_notice)
		else:
			instance_status.text = instance_notice
		return
	var old_name := selected_name
	if runtime.rename_instance(old_name, new_name):
		index_store.move(old_name, new_name)
		mode_preferences.set_value("modes", new_name.uri_encode(), play_mode)
		if mode_preferences.has_section_key("modes", old_name.uri_encode()):
			mode_preferences.erase_section_key("modes", old_name.uri_encode())
		mode_preferences.save(MODES_FILE)
		cover_cache.clear()
		selected_name = new_name
		instance_notice = "Renamed %s to %s." % [old_name, new_name]
	else:
		instance_notice = "Could not rename the instance. Check the name and try again."
	_refresh_instances()
	if current_section == "Instances":
		_render_instances_page()

func _request_remove_selected() -> void:
	if selected_name.is_empty():
		return
	pending_remove_name = selected_name
	remove_confirm.dialog_text = "Remove '%s' from VoxyQuest and delete its instance folder?" % pending_remove_name
	remove_confirm.popup_centered()

func _confirm_remove_instance() -> void:
	if pending_remove_name.is_empty():
		return
	var removing := pending_remove_name
	pending_remove_name = ""
	if runtime.remove_instance(removing):
		index_store.move(removing)
		cover_cache.clear()
		if mode_preferences.has_section_key("modes", removing.uri_encode()):
			mode_preferences.erase_section_key("modes", removing.uri_encode())
			mode_preferences.save(MODES_FILE)
		if selected_name == removing:
			selected_name = ""
		instance_notice = "Removed %s." % removing
	else:
		instance_notice = "Could not remove %s. Make sure Minecraft is not running." % removing
	_refresh_instances()
	if current_section == "Instances":
		_render_instances_page()

func _repair_selected_instance() -> void:
	var selected := _selected_instance()
	if selected.is_empty() or install_busy:
		if is_instance_valid(instance_status):
			instance_status.text = "Select an instance first."
		return
	handled_install_name = ""
	var loader := str(selected.get("loader", "fabric"))
	var started: bool = runtime.install_instance(selected_name, str(selected.get("version", "")), loader) if loader == "neoforge" else runtime.install_instance(selected_name, str(selected.get("version", "")))
	if started:
		install_timer.start()
	_poll_install()

func _refresh_create_build() -> void:
	if is_instance_valid(create_build) and install_version.selected >= 0:
		create_build.populate(runtime, "neoforge" if install_loader.selected == 1 else "fabric", install_version.get_item_text(install_version.selected))

func _apply_loader_build() -> void:
	if install_busy or selected_name.is_empty() or not runtime.has_method("install_build"):
		return
	var selected := _selected_instance()
	handled_install_name = ""
	if runtime.install_build(selected_name, str(selected.version), str(selected.get("loader", "fabric")), edit_build.policy):
		install_timer.start()
		_poll_install()
	else:
		_show_message("Loader unavailable", "Wait for the current download to finish and try again.")

func _start_install() -> void:
	if not is_instance_valid(install_name) or not is_instance_valid(install_version):
		return
	if install_busy:
		return
	if install_version.item_count == 0:
		install_feedback = "No supported runtime versions are available."
		install_status.text = install_feedback
		_show_message("Installation unavailable", install_feedback)
		return
	if install_version.selected < 0:
		install_version.select(0)
	var version := install_version.get_item_text(install_version.selected)
	var loader := "neoforge" if install_loader.selected == 1 else "fabric"
	var new_name := install_name.text.strip_edges()
	if new_name.is_empty():
		new_name = "%s %s" % ["NeoForge" if loader == "neoforge" else "Minecraft", version.replace(".", "-")]
		install_name.text = new_name

	handled_install_name = ""
	var started: bool
	if runtime.has_method("install_build"):
		started = runtime.install_build(new_name, version, loader, create_build.policy)
	else:
		started = runtime.install_instance(new_name, version, loader) if loader == "neoforge" else runtime.install_instance(new_name, version)
	if started:
		install_feedback = "Preparing installation…"
		install_status.text = install_feedback
		install_timer.start()
	else:
		var snapshot: Dictionary = runtime.get_install_snapshot()
		install_feedback = str(snapshot.get("message", "")).strip_edges()
		if install_feedback.is_empty():
			install_feedback = "The Android installer rejected the request. Stop Minecraft, check the instance name, and try again."
		install_status.text = install_feedback
		_show_message("Installation did not start", install_feedback)
	_poll_install()

func _poll_install() -> void:
	var snapshot: Dictionary = runtime.get_install_snapshot()
	var state := str(snapshot.get("state", ""))
	var busy := state == "installing"
	install_busy = busy
	if is_instance_valid(install_submit):
		install_submit.text = "Installing…" if busy else ("Retry install" if state == "error" else "Install")
		install_submit.disabled = busy or not runtime.is_available() or state == "unavailable" or not is_instance_valid(install_version) or install_version.item_count == 0
	if is_instance_valid(install_name):
		install_name.editable = not busy
	if is_instance_valid(install_version):
		install_version.disabled = busy
		install_loader.disabled = busy
		create_build.disabled = busy
	var message := str(snapshot.get("message", "")).strip_edges()
	if not message.is_empty():
		install_feedback = message
	elif busy:
		install_feedback = "Installing Minecraft…"
	if is_instance_valid(install_status):
		install_status.text = install_feedback
	if is_instance_valid(instance_status) and (busy or state == "error"):
		instance_status.text = install_feedback
	if busy:
		_update_play()
		if install_timer.is_stopped():
			install_timer.start()
	else:
		install_timer.stop()
		if state == "installed":
			var installed_name := str(snapshot.get("installed_name", ""))
			if not installed_name.is_empty() and installed_name != handled_install_name:
				handled_install_name = installed_name
				selected_name = installed_name
				instance_notice = "Installed %s." % installed_name
				_refresh_instances()
				if current_section == "Instances":
					_render_instances_page()
	_update_instance_editor_state()
	_update_play()

func _render_mods_page() -> void:
	_clear_workspace()
	icons.queue.clear()
	workspace_title.text = "Mods"
	workspace_subtitle.text = "Find compatible mods and manage what is installed in your world."
	if selected_name.is_empty():
		var empty := _page_card(workspace_body, "Start with an instance", "Mods belong to a Minecraft instance. Pick one to browse compatible releases and manage its JAR files.")
		empty.custom_minimum_size.y = 175
		var choose := _make_button("Open instances  →", _open_section.bind("Instances"), true)
		choose.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
		empty.add_child(choose)
		return

	var selected := _selected_instance()
	workspace_subtitle.text = "%s   ·   %s %s" % [selected_name, _loader_label(selected), str(selected.get("version", ""))]
	last_modrinth_results = ""
	modrinth_hits = []
	modrinth_selected = -1
	preload("res://scripts/mods_view.gd").build(self)
	if not is_instance_valid(mod_remove_confirm):
		mod_remove_confirm = ConfirmationDialog.new()
		mod_remove_confirm.title = "Remove mod"
		mod_remove_confirm.ok_button_text = "Remove"
		mod_remove_confirm.confirmed.connect(_confirm_remove_mod)
		add_child(mod_remove_confirm)
	_refresh_mods_page()
	_poll_modrinth()

func _search_modrinth() -> void:
	if not is_instance_valid(modrinth_search) or selected_name.is_empty():
		return
	last_modrinth_results = ""
	modrinth_hits.clear()
	modrinth_selected = -1
	if is_instance_valid(modrinth_details):
		modrinth_details.text = "Select a result for its description and categories."
	icons.queue.clear()
	for child in modrinth_results.get_children():
		modrinth_results.remove_child(child)
		child.queue_free()
	_show_modrinth_empty("Searching catalog", "Finding builds compatible with your instance…")
	_update_modrinth_install_button()
	var sorts := ["relevance", "downloads", "follows", "newest", "updated"]
	var categories := ["all", "optimization", "utility", "adventure", "library", "decoration"]
	if runtime.search_modrinth_mods(selected_name, modrinth_search.text,
			sorts[modrinth_sort.selected], categories[modrinth_category.selected]):
		modrinth_status.text = "Searching Modrinth…"
		modrinth_timer.start()
	else:
		modrinth_status.text = "Search is unavailable. Use the Android build with the Modrinth bridge."
		for child in modrinth_results.get_children():
			modrinth_results.remove_child(child)
			child.queue_free()
		_show_modrinth_empty("Search unavailable", "Use the Android launcher build to browse Modrinth.")

func _update_modrinth_install_button() -> void:
	if not is_instance_valid(modrinth_install_button):
		return
	modrinth_install_button.disabled = install_busy or modrinth_selected < 0 or modrinth_selected >= modrinth_hits.size()
	if is_instance_valid(modrinth_project_button):
		modrinth_project_button.disabled = modrinth_selected < 0 or modrinth_selected >= modrinth_hits.size()

func _open_modrinth_project() -> void:
	if modrinth_selected < 0 or modrinth_selected >= modrinth_hits.size():
		return
	var id := str(modrinth_hits[modrinth_selected].get("id", ""))
	var safe_id := RegEx.new()
	safe_id.compile("^[A-Za-z0-9]{8,16}$")
	if safe_id.search(id):
		OS.shell_open("https://modrinth.com/mod/%s" % id)

func _install_modrinth() -> void:
	if modrinth_selected < 0 or modrinth_selected >= modrinth_hits.size():
		return
	var id := str(modrinth_hits[modrinth_selected].get("id", ""))
	if runtime.install_modrinth_mod(selected_name, id):
		modrinth_status.text = "Resolving dependencies and downloading…"
		modrinth_install_button.disabled = true
		modrinth_timer.start()
	else:
		modrinth_status.text = "Could not start the install. Wait for the current task to finish."

func _poll_modrinth() -> void:
	if current_section != "Mods" or not is_instance_valid(modrinth_status):
		return
	var snapshot: Dictionary = runtime.get_modrinth_snapshot()
	if str(snapshot.get("search_instance", selected_name)) != selected_name:
		return
	var search_state := str(snapshot.get("search_state", "unavailable"))
	var results: Array = snapshot.get("results", [])
	var signature := JSON.stringify(results) if search_state == "ready" else ""
	if search_state == "ready" and signature != last_modrinth_results:
		last_modrinth_results = signature
		modrinth_hits = results
		modrinth_selected = -1
		icons.queue.clear()
		for child in modrinth_results.get_children():
			modrinth_results.remove_child(child)
			child.queue_free()
		if results.is_empty():
			_show_modrinth_empty("No matching mods", "Try another keyword or category. Results are limited to this Minecraft version.")
		for index in results.size():
			var hit: Dictionary = results[index]
			var card := Button.new()
			card.custom_minimum_size.y = 78
			card.clip_text = true
			card.toggle_mode = true
			card.alignment = HORIZONTAL_ALIGNMENT_LEFT
			card.text = "%s\n%s  ·  %s downloads  ·  %s followers" % [
				str(hit.get("title", "Mod")), str(hit.get("author", "Modrinth")),
				str(hit.get("downloads", 0)), str(hit.get("follows", 0))]
			card.tooltip_text = str(hit.get("description", ""))
			card.add_theme_font_size_override("font_size", 17)
			card.add_theme_stylebox_override("normal", preload("res://scripts/ui_theme.gd").surface(Color("143635"), Color("42605a")))
			card.add_theme_stylebox_override("hover", preload("res://scripts/ui_theme.gd").surface(Color("244c46"), Color("d2b481")))
			card.add_theme_stylebox_override("pressed", preload("res://scripts/ui_theme.gd").surface(Color("355b52"), Color("345d56")))
			card.add_theme_stylebox_override("hover_pressed", preload("res://scripts/ui_theme.gd").surface(Color("355b52"), Color("345d56")))
			card.add_theme_color_override("font_color", Color("fbe6c5"))
			card.add_theme_color_override("font_pressed_color", Color("fff3d7"))
			card.add_theme_color_override("font_hover_color", Color("fff3d7"))
			card.add_theme_color_override("font_hover_pressed_color", Color("fff3d7"))
			card.expand_icon = true
			card.icon = preload("res://assets/textures/mod_fallback.svg")
			card.pressed.connect(_select_modrinth_result.bind(index))
			modrinth_results.add_child(card)
			icons.fetch(str(hit.get("icon_url", "")), card)
		modrinth_status.text = "%d compatible mod(s) found." % results.size() if not results.is_empty() else "No matching %s mods for this version." % _loader_label(_selected_instance())
		modrinth_details.text = "Select a result for its description and categories."
	elif search_state == "searching":
		modrinth_status.text = str(snapshot.get("search_message", "Searching…"))
	elif search_state == "error":
		modrinth_status.text = str(snapshot.get("search_message", "Search failed."))
		if modrinth_results.get_child_count() == 1 and modrinth_results.get_child(0) is PanelContainer:
			var old_placeholder := modrinth_results.get_child(0)
			modrinth_results.remove_child(old_placeholder)
			old_placeholder.queue_free()
			_show_modrinth_empty("Search unavailable", "Check your connection and try again.")
	var install_state := str(snapshot.get("install_state", "idle"))
	var was_busy := install_busy
	install_busy = install_state == "installing"
	if install_busy != was_busy:
		_update_play()
	if install_state == "installing":
		modrinth_status.text = str(snapshot.get("install_message", "Installing…"))
		modrinth_install_button.disabled = true
	elif install_state in ["installed", "error"] and install_state != last_modrinth_install_state:
		modrinth_status.text = str(snapshot.get("install_message", ""))
		if install_state == "installed":
			_refresh_mods_page()
	last_modrinth_install_state = install_state
	if search_state != "searching" and install_state != "installing":
		modrinth_timer.stop()
		_update_modrinth_install_button()

func _select_modrinth_result(index: int) -> void:
	modrinth_selected = index
	for i in modrinth_results.get_child_count():
		var card := modrinth_results.get_child(i) as Button
		card.button_pressed = i == index
	modrinth_status.text = str(modrinth_hits[index].get("title", "Project"))
	var hit: Dictionary = modrinth_hits[index]
	var categories: Array = hit.get("categories", [])
	var labels: Array[String] = []
	for category in categories:
		var label := str(category)
		if label not in ["fabric", "neoforge"] and labels.size() < 3:
			labels.append(label.capitalize())
	modrinth_details.text = "%s\n%s" % [
		str(hit.get("description", "No description available.")).left(125),
		" · ".join(labels) if not labels.is_empty() else "Compatible with this instance"]
	_update_modrinth_install_button()

func _show_modrinth_empty(title: String, detail: String) -> void:
	if not is_instance_valid(modrinth_results):
		return
	var panel := PanelContainer.new()
	panel.custom_minimum_size.y = 112
	panel.add_theme_stylebox_override("panel", preload("res://scripts/ui_theme.gd").surface(Color("143635"), Color("42605a")))
	modrinth_results.add_child(panel)
	var content := VBoxContainer.new()
	content.alignment = BoxContainer.ALIGNMENT_CENTER
	content.add_theme_constant_override("separation", 10)
	panel.add_child(content)
	var glyph := _make_label("◇", 34)
	glyph.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	glyph.add_theme_color_override("font_color", Color("345d56"))
	content.add_child(glyph)
	var heading := _make_label(title, 18)
	heading.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	heading.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
	content.add_child(heading)
	var description := _make_label(detail, 14, true)
	description.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	content.add_child(description)

func _add_mod() -> void:
	if selected_name.is_empty() or install_busy:
		return
	if runtime.add_instance_mod(selected_name):
		mods_status.text = "Choose a mod in the file picker, then refresh this list when you return."
	else:
		mods_status.text = "Could not open mod import. Stop Minecraft and try again."

func _refresh_mods_page() -> void:
	if not is_instance_valid(mods_list):
		return
	inventory.read(runtime.get_instance_mods(selected_name))
	_filter_mods()

func _filter_mods() -> void:
	mods_list.clear()
	mod_toggle_button.disabled = true
	mod_remove_button.disabled = true
	installed_mod_details.text = "Select a mod to inspect its version, description and file."
	displayed_mods = inventory.matching(installed_mod_search.text, installed_mod_filter.selected, installed_mod_sort.selected == 1)
	for entry in displayed_mods:
		var state := "Protected" if entry.required else ("Enabled" if entry.enabled else "Disabled")
		var hint := "   ·   Same title" if entry.duplicate else ""
		mods_list.add_item("%s   %s    ·    %s%s" % [entry.title, entry.version, state, hint], preload("res://assets/textures/mod_fallback.svg"))
		mods_list.set_item_tooltip(mods_list.item_count - 1, "%s\n%s" % [entry.description, entry.filename])
	mods_status.text = "%d shown   ·   %d enabled   ·   %d disabled" % [displayed_mods.size(), inventory.enabled_count, inventory.rows.size() - inventory.enabled_count]
	if not inventory.error.is_empty():
		mods_status.text = inventory.error
	elif inventory.rows.is_empty():
		mods_status.text = "No mods installed. Open Discover or import a file."
	elif displayed_mods.is_empty():
		mods_status.text = "No matches. Try clearing your search or filter."

func _copy_mod_list() -> void:
	if inventory.rows.is_empty():
		mods_status.text = "No mods to copy."
		return
	var report := workspace_subtitle.text + "\n" + inventory.manifest()
	DisplayServer.clipboard_set(report)
	mods_status.text = "Copied %d mods with versions and file names." % inventory.rows.size()

func _on_installed_mod_selected(index: int) -> void:
	if not is_instance_valid(mod_toggle_button) or index < 0 or index >= displayed_mods.size():
		return
	var entry: Dictionary = displayed_mods[index]
	var protected := bool(entry.required)
	mod_toggle_button.disabled = protected or install_busy
	mod_remove_button.disabled = protected or install_busy
	mod_toggle_button.text = "Disable" if bool(entry.enabled) else "Enable"
	if is_instance_valid(installed_mod_details):
		installed_mod_details.text = "%s · %s\n%s" % [str(entry.filename), str(entry.version),
			str(entry.description).left(85) if not str(entry.description).is_empty() else "No description in mod metadata."]

func _toggle_selected_mod() -> void:
	if not is_instance_valid(mods_list):
		return
	var selected_items := mods_list.get_selected_items()
	if selected_items.is_empty() or selected_items[0] >= displayed_mods.size():
		return
	var entry: Dictionary = displayed_mods[selected_items[0]]
	if entry.required or install_busy:
		return
	var result: String = runtime.set_mod_enabled(selected_name, str(entry.filename), not bool(entry.enabled))
	_refresh_mods_page()
	mods_status.text = result

func _request_remove_mod() -> void:
	var selected_items := mods_list.get_selected_items()
	if selected_items.is_empty() or selected_items[0] >= displayed_mods.size():
		return
	if install_busy or displayed_mods[selected_items[0]].required:
		return
	pending_mod_remove = str(displayed_mods[selected_items[0]].filename)
	mod_remove_confirm.dialog_text = "Remove %s from %s? A backup will be kept in this instance." % [pending_mod_remove, selected_name]
	mod_remove_confirm.popup_centered()

func _confirm_remove_mod() -> void:
	if pending_mod_remove.is_empty():
		return
	var result: String = runtime.remove_mod(selected_name, pending_mod_remove)
	pending_mod_remove = ""
	_refresh_mods_page()
	mods_status.text = result

func _render_accounts_page() -> void:
	_clear_workspace()
	workspace_title.text = "Accounts"
	workspace_subtitle.text = "Connect the Microsoft account that owns Minecraft: Java Edition."
	var columns := HBoxContainer.new()
	columns.add_theme_constant_override("separation", 22)
	workspace_body.add_child(columns)
	var account := _page_card(columns, "Microsoft account")
	account_page_title = _make_label("Microsoft account", 23)
	account.add_child(account_page_title)
	account_page_status = _make_label("", 17, true)
	account_page_status.custom_minimum_size.y = 56
	account.add_child(account_page_status)
	account_page_code = LineEdit.new()
	account_page_code.editable = false
	account_page_code.placeholder_text = "Microsoft code appears here"
	account_page_code.custom_minimum_size = Vector2(320, 64)
	account_page_code.add_theme_font_size_override("font_size", 24)
	_field(account, "Microsoft sign-in code", account_page_code)
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 10)
	account_page_action = _make_button("Sign in with Microsoft", _on_accounts_action, true)
	account_page_action.custom_minimum_size.x = 250
	row.add_child(account_page_action)
	account_page_copy = _make_button("Copy code", _copy_account_code)
	row.add_child(account_page_copy)
	account_page_cancel = _make_button("Cancel", _cancel_account_login)
	row.add_child(account_page_cancel)
	retry_account = _make_button("Reconnect", _retry_account)
	row.add_child(retry_account)
	account.add_child(row)
	var guide := _page_card(columns, "Sign in from your headset")
	_detail_row(guide, "01   Get your code", "Select Sign in with Microsoft to get a code.")
	_detail_row(guide, "02   Open Microsoft", "Copy the code, tap Open Microsoft, then enter it in the browser.")
	_detail_row(guide, "03   Return to VoxyQuest", "Finish in the browser. Your account status updates automatically.")
	_refresh_account_page_fields(runtime.get_microsoft_login_snapshot())

func _refresh_account_page_fields(auth: Dictionary) -> void:
	if current_section != "Accounts" or not is_instance_valid(account_page_status):
		return
	var configured := bool(auth.get("configured", false))
	var state := str(auth.get("state", "unavailable"))
	var code := str(auth.get("device_code", ""))
	var profile := str(auth.get("profile_name", ""))
	var error := str(auth.get("error", ""))
	var is_signed_in := bool(auth.get("signed_in", false))

	retry_account.visible = state == "idle" and not profile.is_empty() and not is_signed_in
	account_page_title.text = "Signed in as %s" % profile if is_signed_in else "Microsoft account"
	account_page_code.text = code if state == "waiting_for_user" else ""
	account_page_code.get_parent().visible = state == "waiting_for_user" and not code.is_empty()
	account_page_copy.visible = state == "waiting_for_user" and not code.is_empty()
	account_page_cancel.visible = state in ACTIVE_AUTH_STATES
	account_page_copy.disabled = code.is_empty()
	account_page_cancel.disabled = not (state in ACTIVE_AUTH_STATES)

	if is_signed_in:
		account_page_status.text = "Minecraft account connected."
		account_page_action.text = "Signed in"
		account_page_action.disabled = true
	elif not runtime.is_available():
		account_page_status.text = "Microsoft sign-in requires the Android build."
		account_page_action.disabled = true
	elif not configured:
		account_page_status.text = "This build does not have a Microsoft application client ID configured."
		account_page_action.disabled = true
	elif state == "waiting_for_user" and not code.is_empty():
		account_page_status.text = "Copy the code, then tap Open Microsoft and enter it in the browser."
		account_page_action.text = "Open Microsoft"
		account_page_action.disabled = false
	elif state == "starting":
		account_page_status.text = "Requesting a Microsoft device code…"
		account_page_action.text = "Getting code…"
		account_page_action.disabled = true
	elif state == "exchanging":
		account_page_status.text = "Microsoft verified. Connecting to Xbox Live and Minecraft Services…"
		account_page_action.text = "Finishing sign-in…"
		account_page_action.disabled = true
	elif state == "error":
		account_page_status.text = error if not error.is_empty() else "Microsoft sign-in failed."
		account_page_action.text = "Try again"
		account_page_action.disabled = false
	else:
		account_page_status.text = ("Reconnect %s or sign in again if access expired." % profile) if retry_account.visible else "Sign in with the Microsoft account that owns Minecraft: Java Edition."
		account_page_action.text = "Sign in with Microsoft"
		account_page_action.disabled = false

func _on_accounts_action() -> void:
	var auth: Dictionary = runtime.get_microsoft_login_snapshot()
	var state := str(auth.get("state", "idle"))
	var code := str(auth.get("device_code", ""))
	if state == "waiting_for_user" and not code.is_empty():
		if not runtime.open_microsoft_login_page():
			account_page_status.text = "Could not open the browser. Tap Open Microsoft to retry."
		return
	_on_account_pressed()

func _copy_account_code() -> void:
	var code := str(runtime.get_microsoft_login_snapshot().get("device_code", ""))
	if not code.is_empty():
		DisplayServer.clipboard_set(code)
		if is_instance_valid(account_page_status):
			account_page_status.text = "Microsoft code copied."

func _cancel_account_login() -> void:
	runtime.cancel_microsoft_login()
	_refresh_auth_ui()

func _build_renderer_setting(parent: Control) -> void:
	var card := _page_card(parent, "Renderer",
		"Voxy GLES runs Fabric 1.21.8, 1.21.10 and 1.21.11 with Loader 0.18.1. Other versions use your compatibility renderer.")
	var picker := OptionButton.new()
	picker.name = "RendererPicker"
	picker.custom_minimum_size = Vector2(360, 46)
	picker.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	picker.add_theme_font_size_override("font_size", 17)
	for entry in RENDERERS:
		picker.add_item(str(entry[1]))
	var current: String = runtime.get_renderer()
	for index in RENDERERS.size():
		if RENDERERS[index][0] == current:
			picker.select(index)
	card.add_child(picker)
	renderer_status = _make_label(_renderer_note(_selected_instance()), 15, true)
	card.add_child(renderer_status)
	picker.item_selected.connect(_on_renderer_selected)
	if runtime.has_method("has_voxy_preview") and runtime.has_voxy_preview():
		var preview := _make_button("Open separate demo", _open_voxy_preview)
		preview.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
		card.add_child(preview)
		card.add_child(_make_label("Use Play for your installed worlds and mods. The demo uses separate saves.", 15, true))

func _open_voxy_preview() -> void:
	if not runtime.open_voxy_preview():
		renderer_status.text = "Could not start the Voxy GLES preview."

func _on_renderer_selected(index: int) -> void:
	var saved: bool = runtime.set_renderer(str(RENDERERS[index][0]))
	if is_instance_valid(renderer_status):
		var note := _renderer_note(_selected_instance())
		renderer_status.text = (note if not note.is_empty() else "%s selected" % RENDERERS[index][1]) if saved else "Could not save the renderer choice."
	if saved:
		_update_play()

func _render_settings_page() -> void:
	_clear_workspace()
	workspace_title.text = "Settings"
	workspace_subtitle.text = "Manage your launcher, permissions, and diagnostic logs."
	var columns := HBoxContainer.new()
	columns.add_theme_constant_override("separation", 16)
	workspace_body.add_child(columns)
	var left := VBoxContainer.new()
	left.custom_minimum_size.x = 570
	left.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	left.add_theme_constant_override("separation", 16)
	columns.add_child(left)
	var right := VBoxContainer.new()
	right.custom_minimum_size.x = 570
	right.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	right.add_theme_constant_override("separation", 16)
	columns.add_child(right)
	var selection := _page_card(left, "Play preferences", "Choose which installed instance the Play button opens.")
	_detail_row(selection, "Selected instance", selected_name if not selected_name.is_empty() else "None selected")
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 12)
	selection.add_child(row)
	row.add_child(_make_button("Choose instance", _open_section.bind("Instances"), true))
	var clear_button := _make_button("Clear selection", _clear_instance_selection)
	clear_button.disabled = selected_name.is_empty()
	row.add_child(clear_button)
	_build_renderer_setting(left)
	var microphone := _page_card(left, "Microphone", "Allow voice chat mods to use your headset microphone.")
	microphone_status = _make_label("", 16, true)
	microphone.add_child(microphone_status)
	var microphone_actions := HBoxContainer.new()
	microphone_actions.add_theme_constant_override("separation", 12)
	microphone.add_child(microphone_actions)
	microphone_grant_button = _make_button("Allow microphone", _request_microphone_access, true)
	microphone_actions.add_child(microphone_grant_button)
	microphone_actions.add_child(_make_button("Android app permissions", _open_microphone_app_settings))
	_refresh_microphone_status()
	var branding := _page_card(left, "Launcher logo", "Choose an image for the main menu.")
	var controls := HBoxContainer.new()
	branding.add_child(controls)
	controls.add_child(_make_button("Choose logo", _edit_logo.bind(false)))
	controls.add_child(_make_button("Reset", _edit_logo.bind(true)))
	var shortcuts := _page_card(left, "Shortcuts", "Jump to your account or installed mods.")
	var shortcut_row := HBoxContainer.new()
	shortcut_row.add_theme_constant_override("separation", 12)
	shortcuts.add_child(shortcut_row)
	shortcut_row.add_child(_make_button("Accounts  →", _open_section.bind("Accounts")))
	shortcut_row.add_child(_make_button("Mods  →", _open_section.bind("Mods")))
	var log_info: Dictionary = runtime.get_latest_log_info()
	var logs := _page_card(right, "Launch logs", "Save the captured Minecraft launch log to your device.")
	settings_log_status = _make_label("", 15, true)
	if bool(log_info.get("available", false)):
		settings_log_status.text = "%s · %s KB available" % [
			"Voxy GLES session" if log_info.get("name", "") == "voxy-gles.txt" else ("Latest session" if log_info.get("name", "") == "latestlog.txt" else "Previous session"),
			str(ceili(float(log_info.get("bytes", 0)) / 1024.0))]
	else:
		settings_log_status.text = "No log yet. Launch Minecraft once to capture one."
	logs.add_child(settings_log_status)
	settings_log_export_button = _make_button("Export log  ↓", _export_latest_log, true)
	settings_log_export_button.size_flags_horizontal = Control.SIZE_SHRINK_BEGIN
	settings_log_export_button.disabled = not bool(log_info.get("available", false))
	logs.add_child(settings_log_export_button)
	var info: Dictionary = runtime.get_info()
	var diagnostics := _page_card(right, "Launcher status")
	_detail_row(diagnostics, "Android bridge", str(info.get("bridge_version", "Unavailable")))
	_detail_row(diagnostics, "Game runtime", "Ready" if info.get("pojlib") == "godot_host_ready" else "Not loaded")
	var diagnostic_actions := HBoxContainer.new()
	diagnostic_actions.add_theme_constant_override("separation", 10)
	diagnostics.add_child(diagnostic_actions)
	var refresh := _make_button("Refresh launcher data", _refresh_launcher_data)
	diagnostic_actions.add_child(refresh)
	var copy_input := _make_button("Copy diagnostics", _copy_input_report)
	diagnostic_actions.add_child(copy_input)
	settings_status = _make_label("", 16, true)
	diagnostics.add_child(settings_status)

func _export_latest_log() -> void:
	if runtime.export_latest_log():
		settings_log_status.text = "Choose Downloads or another location to save the log."
	else:
		settings_log_status.text = "Could not open log export. Launch Minecraft first."

func _refresh_microphone_status() -> void:
	if not is_instance_valid(microphone_status):
		return
	match runtime.get_microphone_permission_state():
		"granted":
			microphone_status.text = "Microphone access allowed. Configure voice chat inside Minecraft."
			microphone_grant_button.disabled = true
		"denied":
			microphone_status.text = "Microphone access is off. Allow it to use voice chat."
			microphone_grant_button.disabled = false
		_:
			microphone_status.text = "Microphone permission is available in the Android launcher."
			microphone_grant_button.disabled = true

func _request_microphone_access() -> void:
	if not runtime.request_microphone_access():
		microphone_status.text = "Could not open the microphone permission prompt. Try Android app permissions."
		return
	microphone_status.text = "Waiting for Android microphone permission…"
	await get_tree().create_timer(1.0).timeout
	if current_section == "Settings":
		_refresh_microphone_status()

func _open_microphone_app_settings() -> void:
	if not runtime.open_microphone_app_settings():
		microphone_status.text = "Could not open Android app permissions."

func _notification(what: int) -> void:
	if what == NOTIFICATION_APPLICATION_FOCUS_IN and pending_cover:
		pending_cover = false
		cover_cache.clear()
		_refresh_instances.call_deferred()
	if what == NOTIFICATION_APPLICATION_FOCUS_IN and current_section == "Settings":
		_refresh_logo()
		_refresh_microphone_status()
	if what == NOTIFICATION_APPLICATION_FOCUS_IN and current_section == "Mods":
		_refresh_mods_page()

func _copy_input_report() -> void:
	settings_status.text = "Diagnostics copied for the latest session." if runtime.copy_input_report() else "No report is available yet. Launch a game first."

func _refresh_launcher_data() -> void:
	if runtime.is_available():
		runtime.initialize()
	_refresh_instances()
	_refresh_auth_ui()
	if current_section == "Settings":
		_render_settings_page()
		settings_status.text = "Launcher data refreshed."

func _clear_instance_selection() -> void:
	selected_name = ""
	_remember_selection()
	_refresh_instances()
	if current_section == "Settings":
		_render_settings_page()
		settings_status.text = "Instance selection cleared."

func _retry_account() -> void:
	if runtime.has_method("retry_saved_account") and runtime.retry_saved_account():
		_refresh_auth_ui()
	else:
		account_page_status.text = "Could not reconnect. Check your connection or sign in again."

func _import_world() -> void:
	if not runtime.has_method("import_world") or not runtime.import_world(selected_name):
		instance_notice = "Close the game and finish any active downloads before importing."
		_refresh_instances()

func _edit_logo(reset: bool) -> void:
	if not runtime.has_method("edit_launcher_logo") or not runtime.edit_launcher_logo(reset):
		settings_status.text = "Could not change the logo on this device."
	elif reset:
		_refresh_logo()

func _refresh_logo() -> void:
	if not runtime.has_method("launcher_logo_path") or not is_instance_valid(ridge_menu):
		return
	var badge := ridge_menu.get_node_or_null("LauncherLogo") as TextureRect
	if badge == null:
		return
	var path := str(runtime.launcher_logo_path())
	var picture := Image.new()
	if path.is_empty() or picture.load(path) != OK:
		badge.texture = Ridge._mark("Brand", 48)
		badge.modulate = Ridge.INK
		$ReturnToMenu.icon = Ridge._mark("Brand", 32)
		return
	badge.texture = ImageTexture.create_from_image(picture)
	badge.modulate = Color.WHITE
	var scale_factor := 32.0 / maxi(picture.get_width(), picture.get_height())
	picture.resize(maxi(1, roundi(picture.get_width() * scale_factor)), maxi(1, roundi(picture.get_height() * scale_factor)), Image.INTERPOLATE_LANCZOS)
	$ReturnToMenu.icon = ImageTexture.create_from_image(picture)
