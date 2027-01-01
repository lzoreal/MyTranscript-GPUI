-keep class com.myt.cover.focus.** { *; }

# Keep Media3 / reflection based classes when release minification is enabled.
-dontwarn androidx.media3.**
-dontwarn net.java.dev.jna.**
-dontwarn java.awt.**

# Rust JNI 静态注册按类名+方法名查找，必须保持 RustCore 全体成员原样。
-keep class com.myt.cover.rust.RustCore { *; }

# 凭据加解密仅由 Rust JNI 通过全限定名调用，Kotlin 侧没有直接引用；R8 会把它整类裁掉，
# 导致 :plugin_host 首次写账号凭据时抛 ClassNotFoundException 崩溃。
-keep class com.myt.cover.plugin.PluginCredentialStore { *; }

# Vosk 通过 JNA 回调原生库并反射加载模型类，保留包内全部类与方法。
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }

# WorkManager 通过 Room 反射调用 WorkDatabase_Impl 的无参构造；R8 full mode 下该构造会被当作未使用代码裁掉，
# 导致 release 包在启动初始化 WorkManager 时抛 NoSuchMethodException。保留实现类名与无参构造（含后续 Room 生成类）。
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }

