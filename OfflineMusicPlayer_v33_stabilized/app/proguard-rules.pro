# ==============================================================================
# OfflineMusicPlayer V33 — R8 Full Mode / ProGuard Rules
# ==============================================================================

# 1. Global JNI protection: keep all native methods and their exact descriptor types
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# 2. TagLib 2.x & FFmpeg Metadata JNI (RawTrackMetadata is constructed ONLY via C++ env->NewObject!)
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.RawTrackMetadata {
    public <init>(java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, int, int, long, int, int, byte[]);
    *;
}
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.TagLibMetadataReader { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.TagLibMetadataReader$* { *; }

# 3. Independent FFmpeg 7.1, TinySoundFont MIDI, Spatial Audio & Sound Effects JNI Engines
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.DecodedAudioSpec { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeFormatCapability { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeMidiDecoder { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeMidiDecoder$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.SoundFontLoadStatus { *; }

-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp$* { *; }

# 4. Android Components & Media3 Custom Audio Pipeline
-keep class com.offline.musicplayer.MusicApplication { *; }
-keep class com.offline.musicplayer.MainActivity { *; }
-keep class com.offline.musicplayer.core.audio.service.MusicPlaybackService { *; }
-keep class com.offline.musicplayer.core.audio.engine.IndependentRenderersFactory { *; }
-keep class com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource { *; }
-keep class com.offline.musicplayer.core.audio.engine.IndependentAudioDataSource$Factory { *; }
-keep class com.offline.musicplayer.core.audio.spatial.SpatialAudioProcessor { *; }
-keep class com.offline.musicplayer.core.audio.effects.SoundEffectsProcessor { *; }

# 5. Preserve Kotlin Metadata & Compose/Hilt/Room runtime annotations cleanly
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
