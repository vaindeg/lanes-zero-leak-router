# libbox (gomobile): Go calls these Java classes and methods by name through JNI.
-keep class go.** { *; }
-keep class io.nekohasekai.** { *; }
-keep class * implements io.nekohasekai.libbox.PlatformInterface { *; }
-keep class * implements io.nekohasekai.libbox.CommandServerHandler { *; }
-dontwarn go.**
-dontwarn io.nekohasekai.**
