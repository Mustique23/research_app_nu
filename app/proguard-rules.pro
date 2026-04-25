# POFSensorApp proguard rules.
# kotlinx.serialization: keep @Serializable classes from being obfuscated.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keep,includedescriptorclasses class com.pofsensor.app.**$$serializer { *; }
-keepclassmembers class com.pofsensor.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.pofsensor.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
