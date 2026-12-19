extends RefCounted
## One Android snapshot per refresh. Sorting and searching never call the bridge.

var rows: Array[Dictionary] = []
var enabled_count := 0
var error := ""

func read(snapshot: Dictionary) -> void:
	rows.clear()
	enabled_count = 0
	error = str(snapshot.get("error", ""))
	if not error.is_empty():
		return
	var files: Array = snapshot.get("mods", [])
	var profiles: Array = snapshot.get("profiles", [])
	var counts := {}
	for i in files.size():
		var file := str(files[i])
		var profile: Dictionary = profiles[i] if i < profiles.size() and profiles[i] is Dictionary else {}
		var title := str(profile.get("title", "")).strip_edges()
		if title.is_empty():
			title = file.trim_suffix(".disabled")
		var key := title.to_lower()
		counts[key] = int(counts.get(key, 0)) + 1
		var enabled := bool(profile.get("enabled", not file.ends_with(".disabled")))
		if enabled:
			enabled_count += 1
		var version := str(profile.get("version", ""))
		var description := str(profile.get("description", ""))
		rows.append({
			"title": title, "filename": file, "enabled": enabled, "version": version,
			"description": description, "required": file.to_lower().trim_suffix(".disabled") == "vivecraft.jar",
			"search": " ".join([title, file, version, description]).to_lower()
		})
	for row in rows:
		row["duplicate"] = counts[str(row.title).to_lower()] > 1
	rows.sort_custom(func(a: Dictionary, b: Dictionary):
		return str(a.title).naturalnocasecmp_to(str(b.title)) < 0
	)

func matching(query: String, state: int, descending: bool) -> Array:
	var needle := query.strip_edges().to_lower()
	var result: Array = []
	for row in rows:
		if not needle.is_empty() and needle not in row.search:
			continue
		if state == 1 and not row.enabled or state == 2 and row.enabled:
			continue
		if state == 3 and not row.duplicate or state == 4 and not row.required:
			continue
		result.append(row)
	if descending:
		result.reverse()
	return result

func manifest() -> String:
	var lines := PackedStringArray()
	for row in rows:
		lines.append("%s %s | %s | %s" % [row.title, row.version, "enabled" if row.enabled else "disabled", row.filename])
	return "\n".join(lines)
