package com.example.voicejournal.data

enum class GeminiProvider(
    val prefValue: String,
    val displayLabel: String
) {
    AUTO(
        prefValue = "AUTO",
        displayLabel = "Automatisch (Cloud → On-Device)"
    ),
    ON_DEVICE(
        prefValue = "ON_DEVICE",
        displayLabel = "Gemini Nano (Offline / On-Device)"
    ),
    CLOUD(
        prefValue = "CLOUD",
        displayLabel = "Gemini API (Cloud)"
    );

    companion object {
        fun fromPrefValue(value: String?): GeminiProvider {
            return entries.find { it.prefValue.equals(value?.trim(), ignoreCase = true) } ?: AUTO
        }
    }
}
