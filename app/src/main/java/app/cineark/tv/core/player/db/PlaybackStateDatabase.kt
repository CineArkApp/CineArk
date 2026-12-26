package app.cineark.tv.core.player.db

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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem

/**
 * 播放进度数据库（基于 Room）。
 * 记录每个 item 的续播位置与已读状态，以及用户手动标记的片头片尾时间段（支持按季记忆）。
 */
@Entity(tableName = "playback_position", primaryKeys = ["server_id", "item_id"])
data class PlaybackPosition(
    @ColumnInfo(name = "item_id") val itemId: String,            // Jellyfin/Emby item id
    @ColumnInfo(name = "server_id") val serverId: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "last_played") val lastPlayed: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "watched") val watched: Boolean = false,
    // 一个条目只保留最新待同步快照。空值表示旧版记录或已同步。
    @ColumnInfo(name = "pending_id") val pendingId: String? = null,
    @ColumnInfo(name = "play_session") val playSession: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
    // 停播已经确认或续播重置进行中，余下的操作仅为把 Played 设置到 watched 指定的状态。
    @ColumnInfo(name = "played_change_pending", defaultValue = "0") val playedChangePending: Boolean = false,
)

/** 手动片头片尾标记：剧集按 seriesId+season 记忆，电影按单条目记忆。 */
@Entity(tableName = "intro_manual_mark")
data class IntroManualMark(
    @PrimaryKey @ColumnInfo(name = "scope_key") val scopeKey: String,
    @ColumnInfo(name = "title") val title: String = "",
    @ColumnInfo(name = "intro_start_ms") val introStartMs: Long? = null,
    @ColumnInfo(name = "intro_end_ms") val introEndMs: Long? = null,
    /** 距离影片结尾的片尾偏移量（ms），便于同季集长略有差异时精准对齐。 */
    @ColumnInfo(name = "outro_offset_from_end_ms") val outroOffsetFromEndMs: Long? = null,
    @ColumnInfo(name = "outro_start_ms") val outroStartMs: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
) {
    /** 将本地手动标记转换为当前集数可执行的跳过区间。 */
    fun toIntroSegments(durationMs: Long): List<IntroSegment> = buildList {
        val opEnd = introEndMs
        if (opEnd != null && opEnd > 0L) {
            val opStart = (introStartMs ?: 0L).coerceAtLeast(0L)
            if (opEnd > opStart && (durationMs <= 0L || opEnd < durationMs)) {
                add(IntroSegment(IntroKind.OP, opStart, opEnd, "手动片头", source = "manual", confidence = 1.0f))
            }
        }
        val edStart = when {
            outroOffsetFromEndMs != null && outroOffsetFromEndMs > 0L && durationMs > outroOffsetFromEndMs ->
                durationMs - outroOffsetFromEndMs
            outroStartMs != null && outroStartMs > 0L -> outroStartMs
            else -> null
        }
        if (edStart != null && durationMs > edStart) {
            add(IntroSegment(IntroKind.ED, edStart, durationMs, "手动片尾", source = "manual", confidence = 1.0f))
        }
    }
}

/** 计算手动标记的作用域键：单集优先按「服务器+剧集+季」共享，电影/独立视频按条目隔离。 */
fun buildIntroMarkScopeKey(serverId: String?, item: LibraryItem): String {
    val srv = serverId.orEmpty().trim()
    return if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
        "series:$srv:${item.seriesId}:s${item.parentIndexNumber ?: 0}"
    } else {
        "item:$srv:${item.id}"
    }
}

@Dao
interface PlaybackPositionDao {
    @Query("SELECT * FROM playback_position WHERE server_id = :serverId AND item_id = :itemId LIMIT 1")
    suspend fun get(serverId: String, itemId: String): PlaybackPosition?

    @Query("SELECT * FROM playback_position WHERE server_id = :serverId AND item_id IN (:itemIds)")
    suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pos: PlaybackPosition)

    @Query("UPDATE playback_position SET watched = 1 WHERE server_id = :serverId AND item_id = :itemId")
    suspend fun markWatched(serverId: String, itemId: String)

    @Query("DELETE FROM playback_position WHERE server_id = :serverId AND item_id = :itemId")
    suspend fun delete(serverId: String, itemId: String)

    @Query("DELETE FROM playback_position WHERE pending_id IS NULL AND last_played < :cutoff")
    suspend fun prune(cutoff: Long)
}

@Dao
interface PlaybackSyncDao : PlaybackPositionDao {
    @Query("SELECT * FROM playback_position WHERE pending_id IS NOT NULL ORDER BY last_played")
    suspend fun pending(): List<PlaybackPosition>

    @Query("""UPDATE playback_position SET played_change_pending = 1, play_session = NULL, source_id = NULL
        WHERE server_id = :account AND item_id = :item AND pending_id = :revision""")
    suspend fun confirmStopped(account: String, item: String, revision: String): Int

    @Query("""UPDATE playback_position SET pending_id = NULL, play_session = NULL, source_id = NULL, played_change_pending = 0
        WHERE server_id = :account AND item_id = :item AND pending_id = :revision""")
    suspend fun acknowledge(account: String, item: String, revision: String): Int

    @Query("DELETE FROM playback_position WHERE server_id = :account AND item_id = :item AND pending_id = :revision")
    suspend fun discard(account: String, item: String, revision: String): Int

    @Query("DELETE FROM playback_position WHERE server_id = :account")
    suspend fun clearAccount(account: String)

    @Query("""DELETE FROM intro_manual_mark WHERE instr(scope_key, 'item:' || :account || ':') = 1
        OR instr(scope_key, 'series:' || :account || ':') = 1""")
    suspend fun clearMarks(account: String)
}

@Dao
interface IntroManualMarkDao {
    @Query("SELECT * FROM intro_manual_mark WHERE scope_key = :scopeKey LIMIT 1")
    suspend fun get(scopeKey: String): IntroManualMark?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mark: IntroManualMark)

    @Query("DELETE FROM intro_manual_mark WHERE scope_key = :scopeKey")
    suspend fun delete(scopeKey: String)

    @Query("SELECT * FROM intro_manual_mark ORDER BY updated_at DESC")
    suspend fun listAll(): List<IntroManualMark>

    @Query("DELETE FROM intro_manual_mark")
    suspend fun clearAll()
}

@Database(
    entities = [PlaybackPosition::class, IntroManualMark::class],
    version = 4,
    exportSchema = false,
)
abstract class PlaybackStateDatabase : androidx.room.RoomDatabase() {
    abstract fun playbackPositionDao(): PlaybackSyncDao
    abstract fun introManualMarkDao(): IntroManualMarkDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS intro_manual_mark (
                        scope_key TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        intro_start_ms INTEGER,
                        intro_end_ms INTEGER,
                        outro_offset_from_end_ms INTEGER,
                        outro_start_ms INTEGER,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE playback_position_new (
                        item_id TEXT NOT NULL, server_id TEXT NOT NULL,
                        position_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL,
                        last_played INTEGER NOT NULL, watched INTEGER NOT NULL,
                        PRIMARY KEY(server_id, item_id)
                    )""".trimIndent(),
                )
                db.execSQL(
                    """INSERT INTO playback_position_new
                       SELECT item_id, server_id, position_ms, duration_ms, last_played, watched
                       FROM playback_position""".trimIndent(),
                )
                db.execSQL("DROP TABLE playback_position")
                db.execSQL("ALTER TABLE playback_position_new RENAME TO playback_position")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_position ADD COLUMN pending_id TEXT")
                db.execSQL("ALTER TABLE playback_position ADD COLUMN play_session TEXT")
                db.execSQL("ALTER TABLE playback_position ADD COLUMN source_id TEXT")
                db.execSQL("ALTER TABLE playback_position ADD COLUMN played_change_pending INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile private var INSTANCE: PlaybackStateDatabase? = null
        fun get(context: Context): PlaybackStateDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlaybackStateDatabase::class.java,
                    "playback_state.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build().also { INSTANCE = it }
            }
    }
}
