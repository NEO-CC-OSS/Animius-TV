package com.lanlinju.animius.database_test

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lanlinju.animius.data.local.dao.FavouriteDao
import com.lanlinju.animius.data.local.database.AnimeDatabase
import com.lanlinju.animius.data.local.entity.FavouriteEntity
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class FavouriteDaoTest {
    private lateinit var favouriteDao: FavouriteDao
    private lateinit var animeDatabase: AnimeDatabase

    private var favourite1 = FavouriteEntity(1, "海贼王1", "/video1", "img1", SourceMode.Skr.name)
    private var favourite2 = FavouriteEntity(2, "海贼王2", "/video2", "img2", SourceMode.Skr.name)

    @Before
    fun createDb() {
        val context: Context = ApplicationProvider.getApplicationContext()
        animeDatabase = Room.inMemoryDatabaseBuilder(context, AnimeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        favouriteDao = animeDatabase.favouriteDao()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        animeDatabase.close()
    }

    @Test
    @Throws(Exception::class)
    fun daoInsert_insertsFavouriteIntoDB() = runBlocking {
        addOneFavouriteToDb()
        val allFavourites = favouriteDao.getAllFavourites().first()
        assertEquals(allFavourites[0], favourite1)
    }

    @Test
    @Throws(Exception::class)
    fun daoGetAllFavourites_returnsAllFavouritesFromDB() = runBlocking {
        addTwoFavouriteToDb()
        val allFavourites = favouriteDao.getAllFavourites().first()
        assertEquals(allFavourites[0], favourite1)
        assertEquals(allFavourites[1], favourite2)
    }

    @Test
    @Throws(Exception::class)
    fun daoDeleteFavourites_deletesAllFavouritesFromDB() = runBlocking {
        addTwoFavouriteToDb()
        favouriteDao.deleteFavourite(favourite1)
        favouriteDao.deleteFavourite(favourite2)
        val allItems = favouriteDao.getAllFavourites().first()
        assertTrue(allItems.isEmpty())
    }

    @Test
    @Throws(Exception::class)
    fun daoGetFavourite_returnsFavouriteFromDB() = runBlocking {
        addOneFavouriteToDb()
        val favourite = favouriteDao.getFavouriteByCanonicalKey(favourite1.canonicalKey)
        assertEquals(favourite.first(), favourite1)
    }

    @Test
    @kotlin.jvm.Throws(Exception::class)
    fun daoCheckFavourite_returnsNullFromDB() = runBlocking {
        val favourite = favouriteDao.checkFavouriteByCanonicalKey(
            FavouriteIdentity.canonicalKey(SourceMode.Skr, "/video3")
        ).first()
        assertNull(favourite)
    }

    @Test
    @kotlin.jvm.Throws(Exception::class)
    fun daoCheckFavourite_returnsNotNullFromDB() = runBlocking {
        addOneFavouriteToDb()
        val favourite = favouriteDao.checkFavouriteByCanonicalKey(favourite1.canonicalKey).first()
        assertNotNull(favourite)
    }

    @Test
    fun daoCheckFavourite_sameCmsIdDifferentDomainsIsSameIdentity() = runBlocking {
        val a = FavouriteEntity(
            title = "战车椅子",
            detailUrl = "https://a.example/api.php/provide/vod/?ac=detail&ids=123",
            imgUrl = "",
            source = SourceMode.Lz.name,
        )
        favouriteDao.insertFavourite(a)
        val same = FavouriteIdentity.canonicalKey(
            SourceMode.Lz,
            "https://b.example/api.php/provide/vod/?ac=detail&ids=123",
        )
        assertNotNull(favouriteDao.checkFavouriteByCanonicalKey(same).first())
        assertEquals(a.canonicalKey, same)
    }

    @Test
    fun daoUpdateDetailUrl_keepsIdentity() = runBlocking {
        addOneFavouriteToDb()
        val newUrl = "https://new.example/api.php/provide/vod/?ac=detail&ids=1"
        favouriteDao.updateDetailUrlByCanonicalKey(favourite1.canonicalKey, newUrl)
        val favourite = favouriteDao.getFavouriteByCanonicalKey(favourite1.canonicalKey).first()
        assertEquals(newUrl, favourite?.detailUrl)
    }

    private suspend fun addOneFavouriteToDb() {
        favouriteDao.insertFavourite(favourite1)
    }

    private suspend fun addTwoFavouriteToDb() {
        favouriteDao.insertFavourite(favourite1)
        favouriteDao.insertFavourite(favourite2)
    }
}
