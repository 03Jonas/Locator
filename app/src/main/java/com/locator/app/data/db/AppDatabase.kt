package com.locator.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------- 收藏

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val lat: Double,
    val lon: Double,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Insert
    suspend fun insert(item: FavoriteEntity): Long

    @Delete
    suspend fun delete(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun deleteById(id: Long)

    /**
     * 按坐标找最近的收藏，用于「再点一次取消收藏」。
     * 容差 2e-5 度约 2 米，避免坐标微小漂移导致判不出来。
     */
    @Query(
        "SELECT * FROM favorites WHERE ABS(lat - :lat) < 0.00002 AND ABS(lon - :lon) < 0.00002 LIMIT 1"
    )
    suspend fun findNear(lat: Double, lon: Double): FavoriteEntity?
}

// ---------------------------------------------------------------- 历史

/**
 * 历史点位：每次在地图上选点、搜索命中、坐标输入都会记一条。
 *
 * 和收藏的区别是「自动 vs 手动」——历史用来找回刚才看过的地方，
 * 收藏用来长期保存。所以历史会裁剪，收藏不会。
 */
@Entity(tableName = "history", indices = [Index("createdAt")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val lat: Double,
    val lon: Double,
    /** pick / search / coord / favorite —— 决定列表上那行小字 */
    val kind: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(item: HistoryEntity): Long

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history")
    suspend fun clear()

    @Query("SELECT * FROM history ORDER BY createdAt DESC LIMIT 1")
    suspend fun latest(): HistoryEntity?

    /** 只保留最近 N 条，防止长期使用后无限增长 */
    @Query(
        "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY createdAt DESC LIMIT :keep)"
    )
    suspend fun trim(keep: Int)
}

// ---------------------------------------------------------------- 路线

/**
 * 路线：一串有序坐标 + 速度 + 是否循环。
 *
 * 点用 "lat,lon;lat,lon" 的紧凑字符串存，而不是单独开一张点表：
 * 一条路线通常只有几十个点，点数上限 2000，字符串读写比关联查询简单得多，
 * 也方便直接和 GPX 互转。
 */
@Entity(tableName = "routes")
data class RouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val points: String,
    val speedKmh: Double = 5.0,
    val loop: Boolean = true,
    val distanceMeters: Double = 0.0,
    /** 是否从 GPX 导入，列表上给个标记 */
    val fromGpx: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface RouteDao {
    @Query("SELECT * FROM routes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes WHERE id = :id")
    suspend fun get(id: Long): RouteEntity?

    @Insert
    suspend fun insert(item: RouteEntity): Long

    @Update
    suspend fun update(item: RouteEntity)

    @Query("DELETE FROM routes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(
    entities = [FavoriteEntity::class, HistoryEntity::class, RouteEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun routeDao(): RouteDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "locator.db"
                )
                    // 0.4.0 之前只有一张空的收藏表，没有真实数据，直接重建最省事。
                    // 以后表里真有用户数据了，这里必须换成 Migration。
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
