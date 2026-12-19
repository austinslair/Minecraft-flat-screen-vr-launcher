extends RefCounted
## Local metadata only. Search and sort never read the Android registry.
const PATH := "user://library-index.cfg"
var prefs := ConfigFile.new()
var by_name := {}
var slots := {}
var search_text := {}

func _init() -> void:
	prefs.load(PATH)

func update(instances: Array) -> void:
	by_name.clear()
	slots.clear()
	search_text.clear()
	for entry in instances:
		var title := str(entry.get("name", ""))
		by_name[title] = entry
		slots[title] = slots.size()
		search_text[title] = ("%s %s %s %s" % [title, entry.get("version", ""), entry.get("loader", "fabric"), entry.get("loader_build", "")]).to_lower()

func favorite(title: String) -> bool:
	return bool(prefs.get_value("favorites", title.uri_encode(), false))

func toggle(title: String) -> void:
	prefs.set_value("favorites", title.uri_encode(), not favorite(title))
	prefs.save(PATH)

func launched(title: String) -> void:
	prefs.set_value("recent", title.uri_encode(), int(Time.get_unix_time_from_system()))
	prefs.save(PATH)

func move(old: String, target: String = "") -> void:
	for section in ["favorites", "recent"]:
		var key := old.uri_encode()
		if prefs.has_section_key(section, key):
			if not target.is_empty():
				prefs.set_value(section, target.uri_encode(), prefs.get_value(section, key))
			prefs.erase_section_key(section, key)
	prefs.save(PATH)

func visible_entries(query: String, favorites_only: bool, order: int) -> Array:
	var needle := query.strip_edges().to_lower()
	var results := []
	for title in by_name:
		if favorites_only and not favorite(title):
			continue
		if needle.is_empty() or needle in search_text[title]:
			results.append(by_name[title])
	if order != 0:
		results.sort_custom(func(a: Dictionary, b: Dictionary):
			var first := str(a.name)
			var second := str(b.name)
			if order == 2:
				var left := int(prefs.get_value("recent", first.uri_encode(), 0))
				var right := int(prefs.get_value("recent", second.uri_encode(), 0))
				if left != right:
					return left > right
			return first.naturalnocasecmp_to(second) < 0
		)
	return results
