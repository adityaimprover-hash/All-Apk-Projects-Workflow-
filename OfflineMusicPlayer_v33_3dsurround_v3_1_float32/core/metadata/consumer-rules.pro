-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.RawTrackMetadata {
    public <init>(java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, int, int, long, int, int, byte[]);
    *;
}
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.TagLibMetadataReader { *; }
-keep,includedescriptorclasses class com.offline.musicplayer.core.metadata.TagLibMetadataReader$* { *; }
