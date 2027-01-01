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

fun newAccountId(): String = "acct-" + java.util.UUID.randomUUID()

@Entity(tableName = "server_account", indices = [androidx.room.Index(value = ["server_id"], unique = true)])
data class ServerAccount(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "server_id") val serverId: String,        // 本地账号键。保留旧列名和值，续播和手动标记无需跨库重写。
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
    @ColumnInfo(name = "physical_server_id", defaultValue = "''") val physicalServerId: String = "",
    @ColumnInfo(name = "allow_insecure_http", defaultValue = "0") val allowInsecureHttp: Boolean = false,
)

/** 没有远端实例 ID 的旧记录只在地址也一致时合并。路径可能区分大小写。 */
internal fun ServerAccount.matchesIdentity(other: ServerAccount): Boolean {
    if (userId != other.userId || type != other.type) return false
    if (physicalServerId.isNotBlank() && other.physicalServerId.isNotBlank()) {
        return userId.isNotBlank() && physicalServerId == other.physicalServerId
    }
    return defaultBaseUrl.ifBlank { baseUrl }.trimEnd('/') ==
        other.defaultBaseUrl.ifBlank { other.baseUrl }.trimEnd('/')
}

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
    suspend fun replaceExisting(previous: ServerAccount, updated: ServerAccount): Boolean {
        if (byServerId(previous.serverId) != previous) return false
        upsert(updated)
        return true
    }

    @Transaction
    suspend fun saveLogin(build: (List<ServerAccount>) -> ServerAccount): ServerAccount {
        val account = build(all())
        upsert(account)
        return account
    }

    @Transaction
    suspend fun restoreAccounts(accounts: List<ServerAccount>, commitSettings: (Map<String, String>) -> Unit) {
        val localIds = mutableMapOf<String, String>()
        for (account in accounts) {
            // 导入的设备本地 ID 不能用作本机外键。重复导入同一用户时复用本机记录。
            val matches = all().filter { it.matchesIdentity(account) }
            val existing = matches.firstOrNull { it.serverId == account.serverId } ?: matches.singleOrNull()
            val localId = existing?.serverId ?: newAccountId()
            upsert(account.copy(
                id = existing?.id ?: 0L,
                serverId = localId,
                physicalServerId = account.physicalServerId.ifBlank { existing?.physicalServerId.orEmpty() },
            ))
            localIds[account.serverId] = localId
        }
        commitSettings(localIds)
    }

    @Query("DELETE FROM server_account WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM server_account WHERE server_id = :serverId")
    suspend fun deleteByServerId(serverId: String)

    @Query("UPDATE server_account SET last_used = :ts WHERE id = :id")
    suspend fun touch(id: Long, ts: Long = System.currentTimeMillis())
}

// 删除认证行与登记清理任务同一事务。跨库清理被进程终止时，启动后仅重试明确删除过的账号。
@Entity(tableName = "removed_account")
data class RemovedAccount(@PrimaryKey val account: String)

@Dao
interface RemovedAccountDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(row: RemovedAccount)

    @Query("SELECT account FROM removed_account")
    suspend fun pending(): List<String>

    @Query("DELETE FROM removed_account WHERE account = :id")
    suspend fun finish(id: String)
}

@Database(entities = [ServerAccount::class, RemovedAccount::class], version = 6, exportSchema = false)
abstract class AuthDatabase : androidx.room.RoomDatabase() {
    abstract fun serverAccountDao(): ServerAccountDao
    abstract fun removedAccountDao(): RemovedAccountDao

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

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_account ADD COLUMN physical_server_id TEXT NOT NULL DEFAULT ''")
                // 旧版允许重复 ID。保留所有账号，歧义键对应的记录原样留在播放库，不分配给任一方。
                db.execSQL("""UPDATE server_account SET server_id = 'acct-' || lower(hex(randomblob(16)))
                    WHERE trim(server_id) = '' OR server_id IN
                    (SELECT server_id FROM server_account GROUP BY server_id HAVING count(*) > 1)""")
                db.execSQL("CREATE TABLE removed_account (account TEXT NOT NULL PRIMARY KEY)")
                db.execSQL("CREATE UNIQUE INDEX index_server_account_server_id ON server_account(server_id)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE server_account ADD COLUMN allow_insecure_http INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): AuthDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AuthDatabase::class.java,
                    "auth.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
