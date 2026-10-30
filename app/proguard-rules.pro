# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.biofield.filemanager.**$$serializer { *; }
-keepclassmembers class com.biofield.filemanager.** { *** Companion; }
-keepclasseswithmembers class com.biofield.filemanager.** { kotlinx.serialization.KSerializer serializer(...); }

# Apache Commons Compress references optional codecs we do not ship (org.tukaani:xz IS shipped for 7z/LZMA2).
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn java.beans.**
-dontwarn org.apache.commons.compress.**
-dontwarn javax.annotation.**
