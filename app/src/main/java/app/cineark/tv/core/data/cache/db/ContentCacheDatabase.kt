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
 * 内容缓存数据库（基于 Room）。
 * 缓存 TMDB / IMDb / 豆瓣 / RT 等元数据响应，减少重复请求。
 */
@Entity(tableName = "metadata_cache", primaryKeys = ["provider", "key"])
data class MetadataCache(
    val provider: String,                 // meta_base_v4 | rating_* | person_tmdb_v1 | intro_* | aniskip_mal_v1
    val key: String,                      // 归一化查询键
    @ColumnInfo(name = "payload") val payload: String,   // JSON 响应体（负缓存为空串）
    @ColumnInfo(name = "cached_at") val cachedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "ttl_ms") val ttlMs: Long = 6 * 3600_000L,
    @ColumnInfo(name = "stale_at") val staleAt: Long = cachedAt + ttlMs,
    @ColumnInfo(name = "expire_at") val expireAt: Long = cachedAt + ttlMs,
    @ColumnInfo(name = "is_negative") val isNegative: Boolean = false,
)

@Dao
interface MetadataCacheDao {
    @Query("SELECT * FROM metadata_cache WHERE provider = :p AND key = :k LIMIT 1")
    suspend fun get(p: String, k: String): MetadataCache?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: MetadataCache)

    @Query("DELETE FROM metadata_cache WHERE cached_at < :cutoff")
    suspend fun prune(cutoff: Long)

    @Query("DELETE FROM metadata_cache WHERE expire_at < :nowMs")
    suspend fun pruneExpired(nowMs: Long)

    @Query("DELETE FROM metadata_cache WHERE provider = :p")
    suspend fun clearProvider(p: String)

    @Query("DELETE FROM metadata_cache")
    suspend fun clearAllTables()
}

@Database(entities = [MetadataCache::class], version = 2, exportSchema = false)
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