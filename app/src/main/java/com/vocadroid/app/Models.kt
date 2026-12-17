package com.vocadroid.app

data class NoteBlock(
    var pitchIndex: Int,
    var step: Int,
    var length: Int = 2,
    var lyric: String = "ra",
    var vibratoEnabled: Boolean = false,
    var vibratoDepthCents: Float = 45f,
    var vibratoRateHz: Float = 5.5f,
    var vibratoStartRatio: Float = 0.25f,
    var legatoEnabled: Boolean = true,
    var portamentoMs: Float = 45f,
    var legatoOverlapMs: Float = 35f
)
