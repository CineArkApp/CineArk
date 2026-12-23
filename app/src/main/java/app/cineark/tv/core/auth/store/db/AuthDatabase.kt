package app.cineark.tv.core.auth.store.db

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
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 账号数据库（基于 Room）。
 * 存已登录的 Jellyfin / Emby 服务器账号与令牌。
 */
enum class ServerType { JELLYFIN, EMBY }

@Entity(tableName = "server_account")
data class ServerAccount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "server_id") val serverId: String,        // Jellyfin/Emby server id
    @ColumnInfo(name = "user_id") val userId: String,             // 登录用户 id
    @ColumnInfo(name = "name") val name: String,                  // 显示名
    @ColumnInfo(name = "base_url") val baseUrl: String,           // http(s)://host:port
    @ColumnInfo(name = "access_token") val accessToken: String,   // 鉴权令牌
    @ColumnInfo(name = "type") val type: ServerType,
    @ColumnInfo(name = "last_used") val lastUsed: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "username") val username: String = "",     // 登录用户名（WhoIsWatching 展示）
    @ColumnInfo(name = "avatar_tag") val avatarTag: String = "",  // 用户头像 PrimaryImageTag
    @ColumnInfo(name = "avatar_override_json") val avatarOverrideJson: String = "", // 本地自定义头像（Emoji / 图标库）
    @ColumnInfo(name = "routes_json") val routesJson: String = "[]", // 自定义服务器线路列表
    @ColumnInfo(name = "selected_url") val selectedUrl: String? = null, // 当前选中的自定义线路（null=默认线路）
    @ColumnInfo(name = "default_base_url") val defaultBaseUrl: String = "", // 账号最初的默认线路地址
)

data class ServerProfileUpdate(
    val id: Long,
    val name: String,
    val username: String,
    @ColumnInfo(name = "avatar_tag") val avatarTag: String,
)

@Dao
interface ServerAccountDao {
    @Query("SELECT * FROM server_account ORDER BY last_used DESC")
    suspend fun all(): List<ServerAccount>

    @Query("SELECT * FROM server_account WHERE server_id = :serverId LIMIT 1")
    suspend fun byServerId(serverId: String): ServerAccount?

    @Query("SELECT * FROM server_account ORDER BY last_used DESC LIMIT 1")
    suspend fun active(): ServerAccount?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: ServerAccount): Long

    @Update(entity = ServerAccount::class)
    suspend fun updateProfileFields(profile: ServerProfileUpdate): Int

    /** 网络请求完成后才进入事务，按最新账号检查会话并合并资料。 */
    @Transaction
    suspend fun mergeProfile(
        serverId: String,
        merge: (ServerAccount) -> ServerProfileUpdate?,
    ): ServerAccount? {
        val current = byServerId(serverId) ?: return null
        val fields = merge(current) ?: return null
        if (fields.name == current.name && fields.username == current.username && fields.avatarTag == current.avatarTag) {
            return current
        }
        if (updateProfileFields(fields) != 1) return null
        return current.copy(name = fields.name, username = fields.username, avatarTag = fields.avatarTag)
    }

    @Transaction
    suspend fun restoreAccounts(accounts: List<ServerAccount>, commitSettings: () -> Unit) {
        for (account in accounts) {
            val localId = byServerId(account.serverId)?.id ?: 0L
            upsert(account.copy(id = localId))
        }
        commitSettings()
    }

    @Query("DELETE FROM server_account WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM server_account WHERE server_id = :serverId")
    suspend fun deleteByServerId(serverId: String)

    @Query("UPDATE server_account SET last_used = :ts WHERE id = :id")
    suspend fun touch(id: Long, ts: Long = System.currentTimeMillis())
}

@Database(entities = [ServerAccount::class], version = 4, exportSchema = false)
abstract class AuthDatabase : androidx.room.RoomDatabase() {
    abstract fun serverAccountDao(): ServerAccountDao

    companion object {
        @Volatile private var INSTANCE: AuthDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_account ADD COLUMN username TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_account ADD COLUMN avatar_tag TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_account ADD COLUMN avatar_override_json TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE server_account ADD COLUMN routes_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE server_account ADD COLUMN selected_url TEXT")
                db.execSQL("ALTER TABLE server_account ADD COLUMN default_base_url TEXT NOT NULL DEFAULT ''")
            }
        }

        fun get(context: Context): AuthDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AuthDatabase::class.java,
                    "auth.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
