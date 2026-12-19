extends RefCounted
## Build the two work areas once. Changing tabs retains search and selection.

static func _row(parent: Control) -> HBoxContainer:
	var row := HBoxContainer.new()
	row.add_theme_constant_override("separation", 14)
	parent.add_child(row)
	return row

static func _options(parent: Control, labels: Array, changed: Callable) -> OptionButton:
	var option := OptionButton.new()
	for label in labels:
		option.add_item(label)
	option.custom_minimum_size.y = 48
	option.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	option.item_selected.connect(func(_index: int): changed.call())
	parent.add_child(option)
	return option

static func _search(parent: Control, hint: String) -> LineEdit:
	var field := LineEdit.new()
	field.placeholder_text = hint
	field.clear_button_enabled = true
	field.custom_minimum_size.y = 48
	field.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	parent.add_child(field)
	return field

static func build(ui) -> void:
	var bar := _row(ui.workspace_body)
	var installed := VBoxContainer.new()
	var discover := VBoxContainer.new()
	for page in [installed, discover]:
		page.add_theme_constant_override("separation", 14)
		ui.workspace_body.add_child(page)
	installed.name = "Installed"
	discover.name = "Discover"
	discover.hide()
	var group := ButtonGroup.new()
	for page in [installed, discover]:
		var tab: Button = ui._make_button(str(page.name), func():
			installed.visible = page == installed
			discover.visible = page == discover
		)
		tab.toggle_mode = true
		tab.button_group = group
		tab.button_pressed = page == installed
		tab.name = str(page.name) + "Tab"
		tab.custom_minimum_size.x = 200
		tab.add_theme_font_override("font", preload("res://assets/fonts/Ridge.ttf"))
		tab.add_theme_font_size_override("font_size", 21)
		bar.add_child(tab)
	bar.add_spacer(false)
	bar.add_child(ui._make_button("Change instance", ui._open_section.bind("Home")))
	_installed(ui, installed)
	_discover(ui, discover)

static func _installed(ui, page: Control) -> void:
	var panels := _row(page)
	var list := VBoxContainer.new()
	list.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	list.add_theme_constant_override("separation", 12)
	panels.add_child(list)
	var tools := _row(list)
	ui.installed_mod_search = _search(tools, "Filter by name, file or version")
	ui.installed_mod_search.text_changed.connect(func(_query: String): ui._filter_mods())
	ui.installed_mod_filter = _options(tools, ["All mods", "Enabled", "Disabled", "Same title", "Protected"], ui._filter_mods)
	ui.installed_mod_sort = _options(tools, ["Name A–Z", "Name Z–A"], ui._filter_mods)
	ui.mods_list = ItemList.new()
	ui.mods_list.custom_minimum_size.y = 310
	ui.mods_list.fixed_icon_size = Vector2i(36, 36)
	ui.mods_list.add_theme_font_size_override("font_size", 18)
	ui.mods_list.item_selected.connect(ui._on_installed_mod_selected)
	list.add_child(ui.mods_list)
	ui.mods_status = ui._make_label("", 16, true)
	list.add_child(ui.mods_status)
	var side: VBoxContainer = ui._page_card(panels, "Mod details")
	side.get_parent().custom_minimum_size.x = 440
	side.get_parent().size_flags_horizontal = Control.SIZE_SHRINK_END
	ui.installed_mod_details = ui._make_label("", 17)
	ui.installed_mod_details.custom_minimum_size.y = 96
	side.add_child(ui.installed_mod_details)
	var actions := _row(side)
	ui.mod_toggle_button = ui._make_button("Disable", ui._toggle_selected_mod)
	ui.mod_remove_button = ui._make_button("Remove", ui._request_remove_mod, false, true)
	actions.add_child(ui.mod_toggle_button)
	actions.add_child(ui.mod_remove_button)
	side.add_child(ui._make_label("Removed files are backed up in this instance.", 15, true))
	side.add_child(HSeparator.new())
	side.add_child(ui._make_button("Import JAR or .mrpack", ui._add_mod, true))
	var utilities := _row(side)
	utilities.add_child(ui._make_button("Copy mod list", ui._copy_mod_list))
	utilities.add_child(ui._make_button("Refresh", ui._refresh_mods_page))

static func _discover(ui, page: Control) -> void:
	var tools := _row(page)
	ui.modrinth_search = _search(tools, "Search Modrinth for mods or modpacks")
	ui.modrinth_search.text_submitted.connect(func(_text: String): ui._search_modrinth())
	ui.modrinth_sort = _options(tools, ["Relevance", "Most downloaded", "Most followed", "Newest", "Recently updated"], ui._search_modrinth)
	ui.modrinth_category = _options(tools, ["All categories", "Optimization", "Utility", "Adventure", "Library", "Decoration"], ui._search_modrinth)
	ui.modrinth_search_button = ui._make_button("Search", ui._search_modrinth, true)
	tools.add_child(ui.modrinth_search_button)
	var panels := _row(page)
	var scroll := ScrollContainer.new()
	scroll.custom_minimum_size.y = 338
	scroll.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	scroll.follow_focus = true
	panels.add_child(scroll)
	ui.modrinth_results = VBoxContainer.new()
	ui.modrinth_results.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	ui.modrinth_results.add_theme_constant_override("separation", 8)
	scroll.add_child(ui.modrinth_results)
	ui._show_modrinth_empty("Discover mods", "Search for a project compatible with this instance.")
	var side: VBoxContainer = ui._page_card(panels, "Project")
	side.get_parent().custom_minimum_size.x = 470
	side.get_parent().size_flags_horizontal = Control.SIZE_SHRINK_END
	ui.modrinth_status = ui._make_label("Select a project", 19)
	side.add_child(ui.modrinth_status)
	ui.modrinth_details = ui._make_label("", 17, true)
	ui.modrinth_details.custom_minimum_size.y = 105
	side.add_child(ui.modrinth_details)
	ui.modrinth_install_button = ui._make_button("Install", ui._install_modrinth, true)
	ui.modrinth_project_button = ui._make_button("Project page  ↗", ui._open_modrinth_project)
	for button in [ui.modrinth_install_button, ui.modrinth_project_button]:
		button.disabled = true
		side.add_child(button)
