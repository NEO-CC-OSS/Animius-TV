package com.lanlinju.animius.di

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import com.lanlinju.animius.application.AnimeApplication
import com.lanlinju.animius.data.local.database.AnimeDatabase
import com.lanlinju.animius.data.local.database.MIGRATION_3_4
import com.lanlinju.animius.data.local.database.MIGRATION_4_5
import com.lanlinju.animius.data.repository.FileSourceMatchStore
import com.lanlinju.animius.data.repository.RoomRepositoryImpl
import com.lanlinju.animius.data.repository.SourceMatchStore
import com.lanlinju.animius.domain.repository.RoomRepository
import com.lanlinju.animius.util.ANIME_DATABASE
import com.lanlinju.animius.util.SourceHealthStore
import com.lanlinju.animius.util.SourceSchedule
import com.lanlinju.animius.util.createHttpClient
import com.lanlinju.animius.util.preferences
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import javax.inject.Singleton


@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Singleton
    @Provides
    fun providesAnimeApplication(
        @ApplicationContext app: Context
    ): AnimeApplication {
        return app as AnimeApplication
    }

    @Singleton
    @Provides
    fun providesContext(
        @ApplicationContext app: Context
    ): Context {
        return app
    }

    @Singleton
    @Provides  // The Application binding is available without qualifiers.
    fun providesDatabase(application: Application): AnimeDatabase {
        return Room.databaseBuilder(
            application,
            AnimeDatabase::class.java,
            ANIME_DATABASE,
        ).addMigrations(MIGRATION_3_4, MIGRATION_4_5).build()
        // 已移除 fallbackToDestructiveMigration：原配置在数据库版本升级时直接清空
        // 全部历史/收藏/下载记录。今后给 Entity 加字段/表时必须同步新增 Migration
        // (addMigrations)，否则升级会直接崩溃，而不是静默清库。
    }

    @Singleton
    @Provides
    fun providesRoomRepository(database: AnimeDatabase): RoomRepository {
        return RoomRepositoryImpl(database)
    }

    @Singleton
    @Provides
    fun providesPreferences(@ApplicationContext context: Context): SharedPreferences {
        return context.preferences
    }

    @Singleton
    @Provides
    fun providesSourceMatchStore(@ApplicationContext context: Context): SourceMatchStore {
        return FileSourceMatchStore(context)
    }

    /** 详情选源时间参数（2.1.1 / 07：缓存快速路径 5 s、普通冷却 10 min、风控 2 h 等，常量可调） */
    @Singleton
    @Provides
    fun providesSourceSchedule(): SourceSchedule = SourceSchedule()

    /** 详情选源源级健康记忆（风控/普通失败/快速路径跳过，跨请求生效） */
    @Singleton
    @Provides
    fun providesSourceHealthStore(schedule: SourceSchedule): SourceHealthStore {
        return SourceHealthStore(schedule)
    }

    @Singleton
    @Provides
    fun provideHttpClient(): HttpClient {
        return DefaultHttpClient
    }
}

val DefaultHttpClient = createHttpClient {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                isLenient = true
            },
        )
    }
}
