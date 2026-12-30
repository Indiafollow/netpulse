# ProGuard / R8 rules for NetPulse v5.0
-keepattributes Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-keep class com.netpulse.scanner.data.** { *; }
-keep class com.netpulse.scanner.inspector.** { *; }
-keep class com.netpulse.scanner.monitor.BackgroundMonitorWorker { *; }

# Keep LibVLC JNI bindings intact
-keep class org.videolan.libvlc.** { *; }
-keep interface org.videolan.libvlc.** { *; }

# Keep Media3 audio decoder metadata
-keep class androidx.media3.decoder.** { *; }

# Keep BouncyCastle X.509/PKCS classes for local developer CA generation
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn javax.naming.**

# Built-in SMB2/3 (smbj) & SSH (jsch) clients
-keep class com.netpulse.scanner.remote.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.engio.** { *; }
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.**
-dontwarn com.jcraft.jsch.**
-dontwarn org.slf4j.**
-dontwarn org.ietf.jgss.**
-dontwarn java.lang.management.**
