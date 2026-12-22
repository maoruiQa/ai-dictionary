# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# Anthropic Java SDK uses Jackson reflection
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# JNI bridge for llama.cpp
-keep class dev.aidict.llama.** { *; }
# sherpa-onnx JNI reads Kotlin config classes/fields by name
-keep class com.k2fsa.sherpa.onnx.** { *; }
# Compile-only annotations / JDK-only reflection types referenced by the Anthropic SDK's dependencies
-dontwarn com.google.auto.value.AutoValue
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.lang.reflect.AnnotatedType
