package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject

/**
 * A group of phone abilities (messages, media, location…). Capabilities asks
 * each skill for its tool declarations and offers each tool call to them in turn.
 */
interface PhoneSkill {
    fun declare(d: Decls)
    /** Runs [name] if this skill owns it; null if it doesn't. */
    fun run(name: String, args: JSONObject): String?
}

/** Builds Gemini function declarations with as little noise as possible. */
class Decls(val array: JSONArray = JSONArray()) {
    fun add(name: String, desc: String, vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()) {
        val p = JSONObject()
        props.forEach { p.put(it.first, it.second) }
        val params = JSONObject().put("type", "OBJECT").put("properties", p)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        array.put(JSONObject().put("name", name).put("description", desc).put("parameters", params))
    }

    companion object {
        fun s(desc: String): JSONObject = JSONObject().put("type", "STRING").put("description", desc)
        fun i(desc: String): JSONObject = JSONObject().put("type", "INTEGER").put("description", desc)
        fun b(desc: String): JSONObject = JSONObject().put("type", "BOOLEAN").put("description", desc)
        fun e(desc: String, vararg values: String): JSONObject =
            JSONObject().put("type", "STRING").put("description", desc).put("enum", JSONArray(values.toList()))
    }
}

/** Said when an action that speaks or sends for the user arrives without the user's OK. */
const val NEEDS_CONFIRM = "Not done yet. Read it back to the user exactly and ask them to confirm. " +
        "Call again with confirmed=true only after they clearly say yes."
