# Room & Database entities/DAOs
-keep class com.monitum.app.data.local.entity.** { *; }
-keep class com.monitum.app.data.local.db.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# SQLCipher for Android
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**
-dontwarn net.sqlcipher.**

# Kotlinx Serialization
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.monitum.app.data.backup.**$$serializer { *; }
-keep class com.monitum.app.data.backup.** { *; }
-keep,includedescriptorclasses class com.monitum.app.data.drive.**$$serializer { *; }
-keep class com.monitum.app.data.drive.** { *; }

# Google Identity Services & Credentials
-keep class com.google.android.gms.auth.** { *; }
-keep class androidx.credentials.** { *; }
-dontwarn com.google.android.gms.**

# WorkManager & BroadcastReceivers
-keep class com.monitum.app.reminder.** { *; }
