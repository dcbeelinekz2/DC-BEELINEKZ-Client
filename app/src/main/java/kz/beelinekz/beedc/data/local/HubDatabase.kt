package kz.beelinekz.beedc.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HubDao {
    @Query("SELECT * FROM favorite_hubs ORDER BY lastConnectedMillis DESC, createdAtMillis DESC")
    fun observeAll(): Flow<List<FavoriteHubEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(hub: FavoriteHubEntity): Long

    @Update
    suspend fun update(hub: FavoriteHubEntity)

    @Query("DELETE FROM favorite_hubs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE favorite_hubs SET lastConnectedMillis = :timestamp WHERE id = :id")
    suspend fun markConnected(id: Long, timestamp: Long)
}

@Database(entities = [FavoriteHubEntity::class], version = 1, exportSchema = false)
abstract class HubDatabase : RoomDatabase() {
    abstract fun hubDao(): HubDao

    companion object {
        @Volatile
        private var instance: HubDatabase? = null

        fun getInstance(context: Context): HubDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HubDatabase::class.java,
                    "beedc_hubs.db"
                ).build().also { instance = it }
            }
        }
    }
}

class HubRepository(private val hubDao: HubDao) {
    val favoriteHubs: Flow<List<FavoriteHubEntity>> = hubDao.observeAll()

    suspend fun saveHub(hub: FavoriteHubEntity): Long =
        if (hub.id == 0L) hubDao.insert(hub) else {
            hubDao.update(hub)
            hub.id
        }

    suspend fun deleteHub(id: Long) = hubDao.deleteById(id)

    suspend fun markConnected(id: Long) = hubDao.markConnected(id, System.currentTimeMillis())
}
