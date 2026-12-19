extends OptionButton
## The catalog is fetched off the Android UI thread. Ignore responses for a previous selection.
var revision := 0
var policy := "auto"

func _ready() -> void:
	fit_to_longest_item = false
	custom_minimum_size.y = 48
	item_selected.connect(func(index: int): policy = str(get_item_metadata(index)))

func _choice(label: String, value: String) -> void:
	add_item(label)
	set_item_metadata(item_count - 1, value)
	if value == policy:
		select(item_count - 1)

func populate(runtime: RefCounted, loader: String, minecraft: String, saved := "auto") -> void:
	revision += 1
	var token := revision
	clear()
	policy = saved
	_choice("Auto · latest stable", "auto")
	if loader == "neoforge":
		_choice("Bundled Quest build", "bundled")
	if saved not in ["auto", "bundled"]:
		_choice(saved + " · pinned", saved)
	if minecraft.is_empty() or not runtime.has_method("loader_builds"):
		return
	for attempt in 50:
		if token != revision or not is_inside_tree():
			return
		var response: String = runtime.loader_builds(loader, minecraft)
		if response != "pending":
			var versions: Variant = JSON.parse_string(response)
			if versions is Array and not versions.is_empty():
				for build in versions:
					if str(build) != saved:
						_choice(str(build), str(build))
				return
			break
		await get_tree().create_timer(0.25).timeout
	if revision == token:
		add_item("Catalog offline · reopen to retry")
		set_item_disabled(item_count - 1, true)
