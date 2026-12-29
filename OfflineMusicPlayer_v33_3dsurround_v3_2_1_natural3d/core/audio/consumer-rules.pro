-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeFfmpegDecoder$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeMidiDecoder { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.NativeMidiDecoder$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.decoder.SoundFontLoadStatus { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.spatial.NativeSpatialAudioDsp$* { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.audio.effects.NativeSoundEffectsDsp$* { *; }
-keep class com.offline.musicplayer.core.audio.service.MusicPlaybackService { *; }
