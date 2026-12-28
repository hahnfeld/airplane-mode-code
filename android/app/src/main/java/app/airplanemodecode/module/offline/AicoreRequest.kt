package app.airplanemodecode.module.offline

import com.google.mlkit.genai.common.FunctionArgValue
import com.google.mlkit.genai.common.FunctionCall
import com.google.mlkit.genai.prompt.Content
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.FunctionCallPart
import com.google.mlkit.genai.prompt.FunctionResponsePart
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.PromptPrefix
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.schema.tools.FunctionDeclaration
import com.google.mlkit.genai.schema.tools.FunctionSchema
import com.google.mlkit.genai.schema.tools.FunctionType
import org.json.JSONArray
import org.json.JSONObject

/*
 * A [Chat] as an AICore request, and the calls AICore hands back as [Piece]s: the one place that knows the shape
 * of ML Kit's Prompt API. [Nano] decides what goes in; this only writes it in AICore's terms.
 */

/** The most pictures AICore takes in one request. */
private const val IMAGES = 10

/**
 * [chat] as AICore takes it. With [native] tools, calls and their results are AICore's own
 * function parts and the tools are declared; otherwise all of it is text ([TextTools]). A call
 * to a tool that's no longer offered (it was condensed away) is text either way.
 */
internal fun Nano.request(chat: Chat, model: Nano.Model, native: Boolean, maxOutput: Int, thinking: Boolean = false): GenerateContentRequest {
    val offered = chat.tools.map { it.name }.toSet()
    var system = chat.system
    if (chat.tools.isNotEmpty()) {
        if (!native) system = "$system\n\n${TextTools.instructions(chat)}"
        else chat.forcedTool?.let { system = "$system\n\nFor this reply you must call the $it tool." }
    }
    val systemPart = Feature.SYSTEM_PROMPT in model.features
    // Pictures go to the model as pictures (it reads them: these are multimodal models), the last ten
    // of a conversation, which is as many as AICore takes in a request. An earlier one is said to be gone.
    val pictures = if (setting("images") == "off") emptyList() else
        chat.turns.flatMap { it.pieces }.filterIsInstance<Piece.Image>().takeLast(IMAGES)
    var shown = 0
    val contents = chat.turns.mapIndexed { i, turn ->
        Content.Builder().role(if (turn.user) Content.Role.USER else Content.Role.MODEL).apply {
            // A model without a system prompt of its own is given it at the top of the first turn.
            if (i == 0 && !systemPart && system.isNotBlank()) addPart(TextPart(system))
            for (piece in turn.pieces) addPart(when (piece) {
                is Piece.Text -> TextPart(piece.text)
                is Piece.Call ->
                    if (native && piece.name in offered) FunctionCallPart(FunctionCall(piece.name, arguments(piece.input), piece.id))
                    else TextPart(TextTools.call(piece))
                is Piece.Result ->
                    if (native && piece.name in offered)
                        FunctionResponsePart(piece.id, piece.name, mapOf((if (piece.error) "error" else "output") to piece.text))
                    else TextPart(TextTools.result(piece))
                is Piece.Image ->
                    if (pictures.any { it === piece }) runCatching { ImagePart(piece.bytes).also { shown++ } }
                        .getOrElse { TextPart("[An image was attached here that couldn't be read as one (${piece.type}).]") }
                    else TextPart("[An image was attached here. The on-device model takes $IMAGES in a request, the latest ones; this one isn't among them.]")
            })
        }.build()
    }
    return GenerateContentRequest.Builder(contents).apply {
        if (systemPart && system.isNotBlank()) systemInstruction = SystemInstruction(system)
        maxOutputTokens = maxOutput
        if (thinking) enableThinking = true
        if (cached(chat, model, native, thinking, shown))
            promptPrefix = PromptPrefix(systemPart && system.isNotBlank(), native && chat.tools.isNotEmpty())
        // How freely the model picks its words. Claude Code names no temperature, which leaves the model at its
        // own, and Google's advice for choosing tools on the phone is 0 (and nothing over 0.4): offline set temperature.
        (setting("temperature").toFloatOrNull() ?: chat.temperature)?.let { temperature = it.coerceIn(0f, 1f) }
        if (native && chat.tools.isNotEmpty()) setTools(chat.tools.map { FunctionDeclaration(it.name, it.description, schema(it.schema)) })
    }.build()
}

/**
 * Whether AICore is asked to keep its reading of what every request of a session begins with, the system
 * prompt and the tools (the module's instructions and six tools: some 1,500 tokens the model otherwise reads
 * again each time). It does when the model can (the stable one, on a Pixel 10 Pro). It has to be asked for all
 * of them that are there, and it doesn't do it with thinking on: the library says so, skips the cache then, and
 * goes without it if a request with it fails. Nor with a picture in the request, which the builder refuses outright.
 */
internal fun Nano.cached(chat: Chat, model: Nano.Model, native: Boolean, thinking: Boolean, pictures: Int): Boolean {
    val system = Feature.SYSTEM_PROMPT in model.features && chat.system.isNotBlank()
    val tools = native && chat.tools.isNotEmpty()
    return !thinking && pictures == 0 && (system || tools) && Feature.PREFIX_CACHING in model.features &&
        setting("caching") != "off" && chat.lab["caching"] != "off"
}

/** A JSON schema as AICore's own. What it has no word for (oneOf, patterns, formats) is left out. */
private fun schema(json: JSONObject): FunctionSchema {
    val types = when (val t = json.opt("type")) {
        is String -> listOf(t)
        is JSONArray -> t.strings()
        else -> emptyList()
    }
    val type = types.firstOrNull { it != "null" }
    // No type of its own: the first of its alternatives stands for it.
    if (type == null) (json.optJSONArray("anyOf") ?: json.optJSONArray("oneOf")).objects()
        .firstOrNull { it.optString("type") != "null" }?.let { return schema(it) }
    val properties = json.optJSONObject("properties")?.let { p -> p.keys().asSequence().associateWith { schema(p.optJSONObject(it) ?: JSONObject()) } }
    return FunctionSchema(
        when (type) {
            "string" -> FunctionType.STRING
            "number" -> FunctionType.NUMBER
            "integer" -> FunctionType.INTEGER
            "boolean" -> FunctionType.BOOLEAN
            "array" -> FunctionType.ARRAY
            "object" -> FunctionType.OBJECT
            else -> if (properties != null) FunctionType.OBJECT else FunctionType.STRING
        },
        json.optString("description").ifBlank { null },
        properties,
        json.optJSONArray("required")?.strings(),
        json.optJSONArray("enum")?.strings(),
        null,
        if ("null" in types) true else null,
        json.optJSONObject("items")?.let(::schema),
    )
}

/** A call's arguments as AICore's own, for a call in the conversation so far. */
private fun arguments(json: JSONObject): Map<String, FunctionArgValue> =
    json.keys().asSequence().mapNotNull { key -> argument(json.opt(key))?.let { key to it } }.toMap()

private fun argument(value: Any?): FunctionArgValue? = when (value) {
    is String -> FunctionArgValue.StringValue(value)
    is Boolean -> FunctionArgValue.BoolValue(value)
    is Int -> FunctionArgValue.IntValue(value)
    is Long -> FunctionArgValue.LongValue(value)
    is Number -> FunctionArgValue.DoubleValue(value.toDouble())
    is JSONArray -> FunctionArgValue.ListValue((0 until value.length()).mapNotNull { argument(value.opt(it)) })
    is JSONObject -> FunctionArgValue.MapValue(arguments(value))
    else -> null
}

/** An argument AICore handed over, as JSON. */
private fun json(value: FunctionArgValue): Any = when (value) {
    is FunctionArgValue.StringValue -> value.value
    is FunctionArgValue.BoolValue -> value.value
    is FunctionArgValue.IntValue -> value.value
    is FunctionArgValue.LongValue -> value.value
    is FunctionArgValue.DoubleValue -> value.value
    is FunctionArgValue.ListValue -> JSONArray(value.values.map(::json))
    is FunctionArgValue.MapValue -> JSONObject(value.map.mapValues { json(it.value) })
    else -> value.toString()
}

/** A call AICore's function calling handed over, as the [Piece] the rest of the bridge takes. */
internal fun piece(call: FunctionCall) =
    Piece.Call(call.id?.takeIf { it.isNotBlank() } ?: newId(), call.name, JSONObject(call.arguments.mapValues { json(it.value) }))
