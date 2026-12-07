package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "recognized_persons",
    indices = [
        Index(value = ["isOwner"]),
    ],
)
data class RecognizedPersonEntity(
    @PrimaryKey(autoGenerate = true) val personId: Long = 0L,
    val name: String,
    val isOwner: Boolean = false,
    val avatarCropPath: String = "",
    val photoCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "face_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = RecognizedPersonEntity::class,
            parentColumns = ["personId"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = IntruderPhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["personId"]),
        Index(value = ["photoId"]),
        Index(value = ["capturedAt"]),
    ],
)
data class FaceEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val embeddingId: Long = 0L,
    val personId: Long,
    val photoId: Long,
    val faceBoxJson: String,
    val embeddingJson: String,
    val qualityScore: Float,
    val capturedAt: Long,
)
