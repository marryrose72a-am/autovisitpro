package com.autovisit.pro.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "user_agents")
data class UserAgentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uaString: String,
    val enabled: Boolean = true,
    val lastUsedAt: Long = 0L
)

@Entity(tableName = "proxies")
data class ProxyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheme: String, // http, https, socks5
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: String? = null,
    val enabled: Boolean = true,
    val lastUsedAt: Long = 0L
)

@Dao
interface AppDao {
    @Query("SELECT * FROM user_agents ORDER BY id DESC")
    fun observeUas(): Flow<List<UserAgentEntity>>

    @Query("SELECT * FROM user_agents WHERE enabled = 1")
    suspend fun getEnabledUas(): List<UserAgentEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUas(items: List<UserAgentEntity>)

    @Query("UPDATE user_agents SET lastUsedAt = :ts WHERE id = :id")
    suspend fun markUaUsed(id: Long, ts: Long)

    @Query("SELECT * FROM proxies ORDER BY id DESC")
    fun observeProxies(): Flow<List<ProxyEntity>>

    @Query("SELECT * FROM proxies WHERE enabled = 1")
    suspend fun getEnabledProxies(): List<ProxyEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProxies(items: List<ProxyEntity>)

    @Query("UPDATE proxies SET lastUsedAt = :ts WHERE id = :id")
    suspend fun markProxyUsed(id: Long, ts: Long)
}

@Database(entities = [UserAgentEntity::class, ProxyEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "autovisit.db")
                    .build().also { INSTANCE = it }
            }
    }
}
