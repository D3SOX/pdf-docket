package me.d3sox.pdfwallet.db.di

import android.content.Context
import me.d3sox.pdfwallet.db.AppDatabase
import me.d3sox.pdfwallet.db.CertificateDao
import me.d3sox.pdfwallet.db.TagDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Singleton
    @Provides
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase = AppDatabase.build(context)

    @Provides
    fun provideCertificateDao(database: AppDatabase): CertificateDao = database.certificateDao()

    @Provides
    fun provideTagDao(database: AppDatabase): TagDao = database.tagDao()
}
