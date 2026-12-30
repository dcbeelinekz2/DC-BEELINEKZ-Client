package kz.beelinekz.beedc.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kz.beelinekz.beedc.protocol.HubEncoding

@Entity(tableName = "favorite_hubs")
data class FavoriteHubEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val address: String,
    val city: String,
    val description: String = "",
    val encodingName: String = HubEncoding.CP1251.name,
    val nickOverride: String = "",
    val password: String = "",
    val lastConnectedMillis: Long = 0L,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val encoding: HubEncoding
        get() = runCatching { HubEncoding.valueOf(encodingName) }.getOrDefault(HubEncoding.CP1251)
}
