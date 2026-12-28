package app.airplanemodecode.module.offline

import org.json.JSONObject

/** What answers a [Chat]: the phone's model on the phone ([Nano]), a stand-in in tests. */
internal interface Engine {
    /** Answers [chat] into [reply], starting it once the request is known to fit. Blocks until it's finished or failed. */
    fun answer(chat: Chat, reply: Reply)
    /** About how many tokens [chat] is, without running the model. */
    fun estimate(chat: Chat): Int
    /** How many tokens [chat] is as the model counts it, where it can be asked; otherwise [estimate]. */
    fun count(chat: Chat): Int = estimate(chat)
    /** What the model is and can do, for `offline status`. */
    fun status(): JSONObject
    /** `offline test`: tries the model out, a line of findings at a time. */
    fun test(out: (String) -> Unit)
    /** Whether the phone has a working internet connection right now. */
    fun online(): Boolean = true
    /** Has the model named [model] loaded, ahead of a session's first request. */
    fun warm(model: String) {}
    /** `offline download`: has the model named [model] fetched, a line of progress at a time. */
    fun download(model: String, out: (String) -> Unit)
    /** `offline set`: changes a setting; returns what to tell the user. */
    fun set(key: String, value: String): String
}
