package com.lanlinju.animius.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lanlinju.animius.data.local.entity.FavouriteEntity
import com.lanlinju.animius.util.FAVOURITE_TABLE
import kotlinx.coroutines.flow.Flow

@Dao
interface FavouriteDao {
    @Query("SELECT * FROM $FAVOURITE_TABLE ORDER BY created_at DESC")
    fun getAllFavourites(): Flow<List<FavouriteEntity>>

    @Query("SELECT * FROM $FAVOURITE_TABLE WHERE canonical_key = :canonicalKey")
    fun getFavouriteByCanonicalKey(canonicalKey: String): Flow<FavouriteEntity?>

    @Query("SELECT * FROM $FAVOURITE_TABLE WHERE canonical_key = :canonicalKey")
    fun checkFavouriteByCanonicalKey(canonicalKey: String): Flow<FavouriteEntity?>

    @Delete
    suspend fun deleteFavourite(favourite: FavouriteEntity)

    @Query("DELETE FROM $FAVOURITE_TABLE WHERE canonical_key = :canonicalKey")
    suspend fun deleteFavouriteByCanonicalKey(canonicalKey: String)

    @Query("UPDATE $FAVOURITE_TABLE SET detail_url = :detailUrl WHERE canonical_key = :canonicalKey")
    suspend fun updateDetailUrlByCanonicalKey(canonicalKey: String, detailUrl: String)

    /** 同源全部收藏（2.1.1 / 09：按标题锚互相认，收藏数量级是个位数，扫描成本可忽略） */
    @Query("SELECT * FROM $FAVOURITE_TABLE WHERE source = :source")
    suspend fun getFavouritesBySource(source: String): List<FavouriteEntity>

    /** 多键查收藏（2.1.1 / 09「读时双查」：元数据锚键 + 标题锚键一起观察心形） */
    @Query("SELECT * FROM $FAVOURITE_TABLE WHERE canonical_key IN (:keys)")
    fun getFavouritesByCanonicalKeys(keys: List<String>): Flow<List<FavouriteEntity>>

    /**
     * 锚点升级（2.1.1 / 09）：标题锚（或旧 key）命中后，把这条收藏的 key 改成更稳的元数据锚
     * （`<MODE>|m:<metadataId>`）并写回 metadata_id。只改这一行，不新增、不删除。
     */
    @Query(
        "UPDATE $FAVOURITE_TABLE SET canonical_key = :newKey, metadata_id = :metadataId " +
            "WHERE canonical_key = :oldKey"
    )
    suspend fun promoteCanonicalKey(oldKey: String, newKey: String, metadataId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavourite(favourite: FavouriteEntity)
}
