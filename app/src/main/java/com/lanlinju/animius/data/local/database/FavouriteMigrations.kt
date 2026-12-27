package com.lanlinju.animius.data.local.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room 3→4：收藏表加 `canonical_key`（非空 + 唯一索引），去掉 detail_url 唯一索引，
 * 从旧 detail_url 回填身份并把同一身份的多条旧收藏合并为一条。非破坏性，不丢数据。
 *
 * 新表列顺序与 Room 期望的 schema 一致；索引名与 @Entity 默认命名一致
 * （index_favourite_table_canonical_key）。
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `favourite_table_new` (" +
                "`favourite_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`detail_url` TEXT NOT NULL, " +
                "`img_url` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, " +
                "`canonical_key` TEXT NOT NULL)"
        )

        val legacy = mutableListOf<FavouriteMigrationPlan.LegacyFavourite>()
        db.query(
            "SELECT favourite_id, title, detail_url, img_url, source, created_at " +
                "FROM favourite_table"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                legacy += FavouriteMigrationPlan.LegacyFavourite(
                    favouriteId = cursor.getLong(0),
                    title = cursor.getString(1),
                    detailUrl = cursor.getString(2),
                    imgUrl = cursor.getString(3),
                    source = cursor.getString(4),
                    createdAt = cursor.getLong(5),
                )
            }
        }

        FavouriteMigrationPlan.merge(legacy).forEach { row ->
            db.execSQL(
                "INSERT INTO `favourite_table_new` " +
                    "(`favourite_id`, `title`, `detail_url`, `img_url`, `source`, `created_at`, `canonical_key`) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    row.favouriteId,
                    row.title,
                    row.detailUrl,
                    row.imgUrl,
                    row.source,
                    row.createdAt,
                    row.canonicalKey,
                ),
            )
        }

        db.execSQL("DROP TABLE `favourite_table`")
        db.execSQL("ALTER TABLE `favourite_table_new` RENAME TO `favourite_table`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_table_canonical_key` " +
                "ON `favourite_table` (`canonical_key`)"
        )
    }
}
