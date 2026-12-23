package com.solwhalelabs.phonescanner.pro

enum class ScanSchedule(
    val storageKey: String,
    val intervalHours: Long
) {
    OFF("off", 0L),
    DAILY("daily", 24L),
    WEEKLY("weekly", 168L);

    companion object {
        fun fromKey(raw: String?): ScanSchedule {
            return entries.firstOrNull { it.storageKey == raw } ?: OFF
        }
    }
}
