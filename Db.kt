package com.smartgallery.finder.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "images")
class ImageEntity(
    @PrimaryKey val id: Long,          // MediaStore _ID
    val uri: String,
    val name: String,
    val folder: String,                // relative path, e.g. "DCIM/Camera/"
    val bucketId: String,
    val dateMillis: Long,
    val width: Int,
    val height: Int,
    val labels: String,                // "car:0.91|tree:0.80"
    val ocr: String,                   // recognised text
    val colors: String,                // "black:0.35|white:0.20"
    val clip: ByteArray?               // L2-normalised CLIP image embedding (float32), optional
)

@Dao
interface ImageDao {
    @Query("SELECT * FROM images") suspend fun all(): List<ImageEntity>
    @Query("SELECT id FROM images") suspend fun ids(): List<Long>
    @Query("SELECT id FROM images WHERE clip IS NULL") suspend fun idsWithoutClip(): List<Long>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: ImageEntity)
    @Query("UPDATE images SET clip = :clip WHERE id = :id") suspend fun setClip(id: Long, clip: ByteArray)
    @Query("DELETE FROM images WHERE id IN (:ids)") suspend fun delete(ids: List<Long>)
    @Query("UPDATE images SET clip = NULL") suspend fun clearClips()
    @Query("DELETE FROM images") suspend fun clear()
    @Query("SELECT COUNT(*) FROM images") fun count(): Flow<Int>
    @Query("SELECT COUNT(*) FROM images WHERE clip IS NOT NULL") fun clipCount(): Flow<Int>
}

@Database(entities = [ImageEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): ImageDao
}
