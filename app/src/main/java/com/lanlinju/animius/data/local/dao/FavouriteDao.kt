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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavourite(favourite: FavouriteEntity)
}
