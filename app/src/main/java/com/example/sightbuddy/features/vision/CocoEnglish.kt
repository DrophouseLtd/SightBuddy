package com.example.sightbuddy.features.vision

/**
 * English: the detector's labels are the names. The synonyms below are used in
 * every app language, as people say English words in any of them.
 */
object CocoEnglish : CocoLanguage {
    override fun displayName(label: String): String = label

    override val aliases: Map<String, String> = mapOf(
        "bike" to "bicycle",
        "cycle" to "bicycle",
        "motorbike" to "motorcycle",
        "motor cycle" to "motorcycle",
        "plane" to "airplane",
        "aeroplane" to "airplane",
        "cellphone" to "cell phone",
        "phone" to "cell phone",
        "mobile" to "cell phone",
        "tv screen" to "tv",
        "television" to "tv",
        "telly" to "tv",
        "sofa" to "couch",
        "fridge" to "refrigerator",
        "table" to "dining table",
        "plant" to "potted plant",
        "trafficlight" to "traffic light",
        "stoplight" to "traffic light",
        "hydrant" to "fire hydrant",
        "mug" to "cup",
        "cup" to "cup",
        "glass" to "wine glass",
    )
}
