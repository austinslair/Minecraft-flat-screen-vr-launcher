extends Node
## Bounded thumbnail queue shared across catalog searches.
var queue: Array = []
var active := 0
var cache: Dictionary = {}

func fetch(url: String, card: Button) -> void:
	if not url.begins_with("https://cdn.modrinth.com/"):
		return
	if cache.has(url):
		card.icon = cache[url]
		return
	queue.append({"url": url, "card": card})
	_start_modrinth_icons()

func _start_modrinth_icons() -> void:
	# Decode at most two icons at once so result rendering remains responsive.
	while active < 2 and not queue.is_empty():
		var entry: Dictionary = queue.pop_front()
		var card := entry["card"] as Button
		if not is_instance_valid(card) or not card.is_inside_tree():
			continue
		_request_modrinth_icon(str(entry["url"]), card)

func _request_modrinth_icon(url: String, card: Button) -> void:
	var request := HTTPRequest.new()
	request.timeout = 12.0
	request.body_size_limit = 524288
	add_child(request)
	active += 1
	request.request_completed.connect(func(result: int, response: int, _headers: PackedStringArray, body: PackedByteArray):
		if is_instance_valid(card) and card.is_inside_tree() and result == HTTPRequest.RESULT_SUCCESS and response == 200 and body.size() < 524288:
			var picture := Image.new()
			var format_error := picture.load_png_from_buffer(body)
			if format_error != OK:
				format_error = picture.load_webp_from_buffer(body)
			if format_error == OK:
				picture.resize(48, 48)
				var icon := ImageTexture.create_from_image(picture)
				if cache.size() >= 128:
					cache.erase(cache.keys()[0])
				cache[url] = icon
				card.icon = icon
		request.queue_free()
		active -= 1
		_start_modrinth_icons()
	)
	if request.request(url) != OK:
		request.queue_free()
		active -= 1
		_start_modrinth_icons()
