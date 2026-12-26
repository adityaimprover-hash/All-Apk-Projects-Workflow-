package com.offline.musicplayer.lyrics

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LyricsModule {

    @Binds
    @Singleton
    abstract fun bindHybridAIProvider(impl: AutoLyricsTranscriptionProvider): HybridAIProvider
}
