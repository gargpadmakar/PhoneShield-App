# PhoneShield R8 / ProGuard Rules

# Preserve line numbers for release crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.padmakar.phonesehield.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.padmakar.phonesehield.ui.navigation.** {
    *** Companion;
}

# Room & Entity Enum Converters
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
-keepclassmembers enum com.padmakar.phonesehield.domain.model.** { *; }

# DeviceAdminReceiver & Service/Receiver entrypoints
-keep class com.padmakar.phonesehield.receiver.** extends android.app.admin.DeviceAdminReceiver { *; }
-keep class com.padmakar.phonesehield.receiver.** extends android.content.BroadcastReceiver { *; }
-keep class com.padmakar.phonesehield.service.** extends android.app.Service { *; }
