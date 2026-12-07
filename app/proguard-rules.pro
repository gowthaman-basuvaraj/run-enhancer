# kotlinx-serialization keeps its serializers in companion objects and generated classes
# that R8 cannot see are used. Without these rules a release build parses a perfectly good
# plan file into nothing and reports that the file is broken -- the worst kind of bug,
# because it happens only in the build nobody runs locally.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class com.gowthaman.steady.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.gowthaman.steady.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.gowthaman.steady.data.**$$serializer { *; }
