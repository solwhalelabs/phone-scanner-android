package com.solwhalelabs.phonescanner.engine

import org.json.JSONObject

object IndicatorLoader {

    fun parseJson(rawJson: String): List<IndicatorRule> {
        val root = JSONObject(rawJson)
        val array = root.optJSONArray("indicators") ?: return emptyList()
        val rules = mutableListOf<IndicatorRule>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            val family = item.optString("family", "").trim()
            val pattern = item.optString("pattern", "").trim().lowercase()
            val source = item.optString("source", "").trim()
            val matchType = when (item.optString("matchType", "prefix").lowercase()) {
                "exact" -> MatchType.EXACT
                else -> MatchType.PREFIX
            }
            if (id.isNotEmpty() && family.isNotEmpty() && pattern.isNotEmpty()) {
                rules.add(
                    IndicatorRule(
                        id = id,
                        family = family,
                        matchType = matchType,
                        pattern = pattern,
                        source = source
                    )
                )
            }
        }
        return rules
    }
}
