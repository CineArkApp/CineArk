package app.cineark.tv.core.data.cache.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room

/**
 * 内容缓存数据库（重写自 core.data.cache.db.ContentCacheDatabase）。
 * 缓存 TMDB / IMDb / 豆瓣 / RT 等元数据响应，减少重复请求。
 */
@Entity(tableName = "metadata_cache", primaryKeys = ["provider", "key"])
data class MetadataCache(
    val provider: String,                 // tmdb | imdb | douban | rottentomatoes
    val key: String,                      // 归一化查询键
    @ColumnInfo(name = "payload") val payload: String,   // JSON 响应体
    @ColumnInfo(name = "cached_at") val cachedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "ttl_ms") val ttlMs: Long = 6 * 3600_000L,
)

@Dao
interface MetadataCacheDao {
    @Query("SELECT * FROM metadata_cache WHERE provider = :p AND key = :k LIMIT 1")
    suspend fun get(p: String, k: String): MetadataCache?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: MetadataCache)

    @Query("DELETE FROM metadata_cache WHERE cached_at < :cutoff")
    suspend fun prune(cutoff: Long)

    @Query("DELETE FROM metadata_cache")
    suspend fun clearAllTables()
}

@Database(entities = [MetadataCache::class], version = 1, exportSchema = false)
abstract class ContentCacheDatabase : androidx.room.RoomDatabase() {
    abstract fun metadataCacheDao(): MetadataCacheDao

    companion object {
        @Volatile private var INSTANCE: ContentCacheDatabase? = null
        fun get(context: Context): ContentCacheDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ContentCacheDatabase::class.java,
                    "content_cache.db",
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
    }
}