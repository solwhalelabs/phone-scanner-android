package com.solwhalelabs.phonescanner.engine

import org.json.JSONObject

object IndicatorLoader {

    /** Parses the bundled AssoEchap stalkerware-indicators package list (exact package IDs). */
    fun parseJson(rawJson: String): List<IndicatorRule> {
        val root = JSONObject(rawJson)
        val source = root.optString("source", "AssoEchap / Coalition Against Stalkerware (stalkerware-indicators)")
        val array = root.optJSONArray("indicators") ?: return emptyList()
        val rules = mutableListOf<IndicatorRule>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val pkg = item.optString("package", "").trim()
            if (pkg.isEmpty()) continue
            val name = item.optString("name", "").trim().ifEmpty { pkg }
            rules.add(
                IndicatorRule(
                    id = pkg,
                    family = name,
                    matchType = MatchType.EXACT,
                    pattern = pkg.lowercase(),
                    source = source
                )
            )
        }
        return rules
    }
}
