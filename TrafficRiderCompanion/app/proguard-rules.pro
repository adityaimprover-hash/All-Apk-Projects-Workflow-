# Shizuku user service: the class is loaded by name from the APK inside the
# Shizuku server process, so it must survive shrinking.
-keep class com.adityasingh.trcompanion.shell.UserService { *; }
-keep class com.adityasingh.trcompanion.IFileService { *; }
-keep class com.adityasingh.trcompanion.IFileService$Stub { *; }
