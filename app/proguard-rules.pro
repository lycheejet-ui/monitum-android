# Keep Room entities/DAOs and Kotlinx Serialization models
-keep class com.monitum.app.data.local.entity.** { *; }
-keep class com.monitum.app.data.backup.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn net.sqlcipher.**
