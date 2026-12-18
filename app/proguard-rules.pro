-repackageclasses ''
-allowaccessmodification

# NativeInterface is called from the gomobile core through JNI
-keep class io.nekohasekai.sagernet.matsuri.NativeInterface { *; }
# OutboundFactory instantiates the profile types reflectively by class name
-keep class io.nekohasekai.sagernet.outbound.types.** { *; }
# PreferenceBinding reads and writes the public @JvmField members by name
-keepclassmembers class io.nekohasekai.sagernet.outbound.** {
    public <fields>;
}
# gomobile interfaces are invoked from native code through JNI/proxies
-keep class * implements io.throneproj.mobile.** { *; }
-keep class io.throneproj.mobile.** { *; }
# Loaded by name from app_process as the uid 0 helper.
-keep class io.nekohasekai.sagernet.root.RootHelper { *; }
# WorkManager instantiates workers reflectively
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Clean Kotlin
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
    static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    static void checkFieldIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
    static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
    static void checkNotNull(java.lang.Object);
    static void checkNotNull(java.lang.Object, java.lang.String);
    static void checkNotNullParameter(java.lang.Object, java.lang.String);
    static void throwUninitializedPropertyAccessException(java.lang.String);
}

# SnakeYaml
-keep class org.yaml.snakeyaml.** { *; }

-keepattributes SourceFile

-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn java.beans.Transient
-dontwarn java.beans.VetoableChangeListener
-dontwarn java.beans.VetoableChangeSupport
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
-dontwarn org.bouncycastle.jce.provider.BouncyCastleProvider
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
-dontwarn java.beans.PropertyVetoException

# COUI (Compose Multiplatform library) + kotlinx serialization for coui-nav routes
-dontwarn io.github.suqi8.coui.kmp.**
-keep class io.nekohasekai.sagernet.coui.Route { *; }
-keep class io.nekohasekai.sagernet.coui.Route$* { *; }
-keep,includedescriptorclasses class io.nekohasekai.sagernet.coui.**$$serializer { *; }
