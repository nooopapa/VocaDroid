package com.vocadroid.app

data class NoteBlock(
    val pitchIndex: Int,
    val step: Int,
    var length: Int = 2,
    val lyric: String = "la"
)
