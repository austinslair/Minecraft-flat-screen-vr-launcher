extends RefCounted
## Shared control styling for the launcher and its dynamically created pages.

static func surface(fill: Color, border: Color) -> StyleBoxFlat:
	var box := StyleBoxFlat.new()
	box.bg_color = fill
	box.border_color = border
	box.set_border_width_all(1)
	box.set_corner_radius_all(3)
	box.content_margin_left = 16
	box.content_margin_right = 16
	box.content_margin_top = 12
	box.content_margin_bottom = 12
	return box

static func create() -> Theme:
	var result := Theme.new()
	result.default_font = preload("res://assets/fonts/DejaVuSans.ttf")
	result.default_font_size = 18
	var field := surface(Color("123538"), Color("486564"))
	var muted := surface(Color("102c30"), Color("344e4e"))
	var focus := surface(Color.TRANSPARENT, Color("efd19e"))
	var selected := surface(Color("315653"), Color("a69270"))
	for type in ["LineEdit", "OptionButton", "Button"]:
		result.set_stylebox("normal", type, field)
		result.set_stylebox("hover", type, surface(Color("214543"), Color("ae9e7f")))
		result.set_stylebox("pressed", type, selected)
		result.set_stylebox("focus", type, focus)
		result.set_stylebox("disabled", type, muted)
		result.set_stylebox("read_only", type, muted)
		result.set_color("font_color", type, Color("faeacf"))
		result.set_color("font_disabled_color", type, Color("92a6a1"))
		result.set_color("font_uneditable_color", type, Color("d4dfcf"))
		result.set_color("font_placeholder_color", type, Color("b4c4ba"))
		result.set_color("caret_color", type, Color("faeacf"))
		result.set_color("selection_color", type, Color("52675d"))
	result.set_stylebox("panel", "ItemList", field)
	result.set_stylebox("selected", "ItemList", selected)
	result.set_stylebox("selected_focus", "ItemList", selected)
	result.set_stylebox("cursor", "ItemList", focus)
	result.set_stylebox("cursor_unfocused", "ItemList", StyleBoxEmpty.new())
	result.set_constant("v_separation", "ItemList", 16)
	result.set_color("font_color", "ItemList", Color("faeacf"))
	result.set_color("font_selected_color", "ItemList", Color("ffe2ad"))
	result.set_stylebox("panel", "PopupMenu", field)
	result.set_stylebox("hover", "PopupMenu", selected)
	result.set_constant("v_separation", "PopupMenu", 16)
	var scroll := surface(Color("102c2e"), Color.TRANSPARENT)
	scroll.content_margin_left = 7
	scroll.content_margin_right = 7
	result.set_stylebox("scroll", "VScrollBar", scroll)
	for state in ["grabber", "grabber_highlight", "grabber_pressed"]:
		result.set_stylebox(state, "VScrollBar", surface(Color("a5b7a9"), Color.TRANSPARENT))
	for kind in ["Button", "OptionButton", "CheckBox", "CheckButton", "PopupMenu", "Label", "RichTextLabel"]:
		result.set_color("font_color", kind, Color("ffeaca"))
		for state in ["hover", "pressed", "hover_pressed", "focus"]:
			result.set_color("font_" + state + "_color", kind, Color("fff5df"))
	result.set_stylebox("panel", "AcceptDialog", surface(Color("092627"), Color("62746b")))
	result.set_stylebox("separator", "HSeparator", StyleBoxLine.new())
	var frame := surface(Color("062324"), Color("b6a47f"))
	frame.content_margin_top = 40
	for state in ["embedded_border", "embedded_unfocused_border"]:
		result.set_stylebox(state, "Window", frame)
	result.set_color("title_color", "Window", Color("ffeaca"))
	result.set_font("title_font", "Window", preload("res://assets/fonts/Ridge.ttf"))
	result.set_font_size("title_font_size", "Window", 19)
	result.set_constant("title_height", "Window", 36)
	result.set_stylebox("panel", "TooltipPanel", surface(Color("082725"), Color("637b70")))
	result.set_color("font_color", "TooltipLabel", Color("ffeaca"))
	return result
