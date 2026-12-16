# RetroCrate's own classes are kept whole: R8 still optimizes every library (Compose above all),
# which is where the speed comes from, and nothing in the app can break from being renamed or
# removed (serializers, reflection, JNI callbacks).
-keep class com.kayanne.retrocrate.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable

# 7-Zip-JBinding: the native library calls back into these classes by name.
-keep class net.sf.sevenzipjbinding.** { *; }

# kotlinx-serialization: generated serializers are looked up through companions.
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * { kotlinx.serialization.KSerializer serializer(...); }

# Optional dependencies of libraries that the app never uses.
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.tukaani.xz.**
-dontwarn com.google.re2j.**
-dontwarn org.osgi.**
-dontwarn javax.annotation.**
-dontwarn org.jspecify.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
