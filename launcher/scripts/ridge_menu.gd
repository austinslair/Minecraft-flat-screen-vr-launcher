extends TextureRect

signal navigate(section: String)
signal launch
signal mode_changed(index: int)

const FACE = preload("res://assets/fonts/Ridge.ttf")
const INK = Color("ffeaca")
const MARKS = {
	"Create": "M4 12H20M12 4V20",
	"Brand": "M2 10L7 3L12 9L17 3L22 10L12 21Z M5 11L8 9L12 14L16 9L19 11",
	"Profile": "M5 9L12 16L19 9",
	"Play": "M12 1L14 10L23 12L14 14L12 23L10 14L1 12L10 10Z",
	"Instances": "M2 7L12 2L22 7L12 12Z M2 12L12 17L22 12 M2 17L12 22L22 17",
	"Mods": "M3 7L12 2L21 7V17L12 22L3 17Z M3 7L12 12L21 7 M12 12V22",
	"Settings": "M3 6H8M12 6H21M3 12H14M18 12H21M3 18H6M10 18H21 M8 4H12V8H8Z M14 10H18V14H14Z M6 16H10V20H6Z",
	"Accounts": "M8 7A4 4 0 1 0 16 7A4 4 0 1 0 8 7 M4 21V19Q4 14 12 14Q20 14 20 19V21Z",
	"VR": "M3 6H21L23 17H15L12 14L9 17H1Z M6 11H8 M16 11H18",
	"Flat": "M2 4H22V17H2Z M12 17V21M7 21H17"
}

func _ready() -> void:
	texture = preload("res://assets/textures/ridge.jpg")
	expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_COVERED
	set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	var fade := Gradient.new()
	fade.colors = PackedColorArray([Color.WHITE, Color.TRANSPARENT])
	var ramp := GradientTexture2D.new()
	ramp.gradient = fade
	ramp.fill_from = Vector2(0.26, 0)
	ramp.fill_to = Vector2(0.54, 0)
	var veil := TextureRect.new()
	veil.texture = ramp
	veil.modulate = Color("001a1c")
	veil.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	add_child(veil)
	veil.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	_label("Brand", "VoxyQuest", 54, 30)
	_action("Profile", "", 60, 196, 600, 55, _go.bind("Home"))
	_label("Detail", "", 284, 24)
	_action("Play", "Play", 60, 403, 234, 55, func(): launch.emit())
	_action("VR", "VR", 308, 403, 120, 24, func(): mode_changed.emit(0))
	_action("Flat", "Flat screen", 438, 403, 235, 24, func(): mode_changed.emit(1))
	_label("Status", "", 485, 18)
	_action("Instances", "Instances", 60, 568, 460, 38, _go.bind("Home"))
	_action("Mods", "Mods", 60, 664, 460, 38, _go.bind("Mods"))
	_action("Settings", "Settings", 60, 760, 460, 38, _go.bind("Settings"))
	_action("Accounts", "Accounts", 60, 856, 460, 38, _go.bind("Accounts"))
	var buttons := find_children("*", "Button", false, false)
	for i in buttons.size():
		buttons[i].focus_next = buttons[i].get_path_to(buttons[(i + 1) % buttons.size()])
		buttons[i].focus_previous = buttons[i].get_path_to(buttons[i - 1])

func _go(section: String) -> void:
	navigate.emit(section)

static func _mark(key: String, side: int) -> ImageTexture:
	var bitmap := Image.new()
	var svg := '<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 24 24"><path fill="none" stroke="white" stroke-width="1.7" stroke-linejoin="round" d="%s"/></svg>'
	bitmap.load_svg_from_string(svg % [side, side, MARKS[key]])
	return ImageTexture.create_from_image(bitmap)

func _label(key: String, caption: String, y: int, points: int) -> void:
	var label := Label.new()
	label.name = key
	label.position = Vector2(72, y)
	label.size = Vector2(590, 56)
	label.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	label.clip_text = true
	label.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	label.text = caption
	label.add_theme_color_override("font_color", INK)
	label.add_theme_font_override("font", FACE)
	label.add_theme_font_size_override("font_size", points)
	add_child(label)
	if key == "Brand":
		label.position.x = 131
		var logo := TextureRect.new()
		logo.name = "LauncherLogo"
		logo.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
		logo.stretch_mode = TextureRect.STRETCH_KEEP_ASPECT_CENTERED
		logo.size = Vector2(48, 48)
		logo.texture = _mark(key, 48)
		logo.modulate = INK
		logo.position = Vector2(72, y + 4)
		add_child(logo)

func _action(key: String, caption: String, x: int, y: int, width: int, points: int, callback: Callable) -> void:
	var button := Button.new()
	button.name = key
	button.text = caption
	button.position = Vector2(x, y)
	button.size = Vector2(width, 86)
	button.clip_text = true
	button.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	button.alignment = HORIZONTAL_ALIGNMENT_LEFT
	button.icon = _mark(key, 30 if points < 30 or key == "Profile" else 44)
	if key == "Profile":
		button.icon_alignment = HORIZONTAL_ALIGNMENT_RIGHT
	button.add_theme_constant_override("h_separation", 12)
	button.add_theme_font_override("font", FACE)
	button.add_theme_font_size_override("font_size", points)
	for state in ["normal", "hover", "pressed", "focus", "disabled", "hover_pressed"]:
		var box := StyleBoxFlat.new()
		box.content_margin_left = 10
		box.content_margin_right = 10
		box.bg_color = Color.TRANSPARENT if state in ["normal", "disabled"] else Color("fff0d515")
		button.add_theme_stylebox_override(state, box)
		var suffix: String = "" if state == "normal" else "_" + state
		var ink := INK if state == "normal" else Color.WHITE
		if state == "disabled":
			ink = Color("bcaf99")
		button.add_theme_color_override("font" + suffix + "_color", ink)
		button.add_theme_color_override("icon" + suffix + "_color", ink)
	button.mouse_default_cursor_shape = Control.CURSOR_POINTING_HAND
	button.pressed.connect(callback)
	add_child(button)

func sync(title: String, detail: String, status: String, play: Button, mode: String, renderer_note := "") -> void:
	$Profile.text = title if not title.is_empty() else "Choose instance"
	$Detail.text = detail
	$Status.text = status.capitalize() if play.disabled and status != "CHOOSE AN INSTANCE" else renderer_note
	$Play.disabled = play.disabled
	$Play.tooltip_text = play.tooltip_text
	for button in [$VR, $Flat]:
		var active: bool = (button == $VR) == (mode == "vr")
		button.modulate = Color.WHITE if active else Color("ffffffbb")
		for state in ["normal", "hover", "pressed", "focus"]:
			var box: StyleBoxFlat = button.get_theme_stylebox(state)
			box.border_color = INK
			box.border_width_bottom = 3 if active else 0
