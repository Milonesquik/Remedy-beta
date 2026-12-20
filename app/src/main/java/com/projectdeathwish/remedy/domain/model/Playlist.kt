package com.projectdeathwish.remedy.domain.model

/** Una playlist del usuario: solo guarda los ids de MediaStore de sus canciones (en orden). */
data class Playlist(
    val id: String,
    val name: String,
    val songIds: List<Long>,
    val createdAt: Long,
)
