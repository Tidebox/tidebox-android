# kotlinx.serialization, Retrofit, OkHttp, Room, WorkManager and Media3 ship
# their own consumer rules. Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Retrofit service interface (generic signatures are needed for suspend + Response<T>)
-keep,allowobfuscation,allowshrinking interface dev.tidebox.app.data.api.TideboxApi
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

# ZXing is used reflection-free, nothing to keep.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# osmdroid (photo map): tile sources and providers are looked up by name in
# places; keep it whole rather than risk a map that fails only in release.
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# A release must come out the same for whoever builds it (README, "Checking a
# release"). R8 narrows the type of a parameter of this function (and of the
# access$ method that calls it) in some builds and not in others, with the same
# source and tools: without this rule about one build in four differs. It can
# go when R8 no longer does it.
-keepclassmembers,allowshrinking,allowobfuscation class kotlinx.coroutines.flow.FlowKt__LimitKt {
    *** *emitAbort*(...);
}
