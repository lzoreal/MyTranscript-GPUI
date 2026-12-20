# Keep Media3 / reflection based classes when release minification is enabled.
-dontwarn androidx.media3.**
-dontwarn net.java.dev.jna.**
-dontwarn java.awt.**

# Rust JNI 静态注册按类名+方法名查找，必须保持 RustCore 全体成员原样。
-keep class com.myt.cover.rust.RustCore { *; }

# Vosk 通过 JNA 回调原生库并反射加载模型类，保留包内全部类与方法。
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
