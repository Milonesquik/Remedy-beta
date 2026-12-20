# Project Deathwish · Remedy — reglas R8
# Las librerías (Media3, Compose, Coil, Glance, coroutines, kotlinx.serialization) traen sus propias reglas
# "consumer"; aquí van las propias y un refuerzo para lo que más suele romperse en el release.

# --- Atributos que R8 necesita conservar (genéricos, anotaciones, clases internas, metadatos de Kotlin) ---
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,*Annotation*,Exceptions,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
-renamesourcefileattribute SourceFile

# --- AutoMix IA: ONNX Runtime (JNI + reflexión interna). No se toca nada de su paquete ---
-keep class ai.onnxruntime.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn ai.onnxruntime.**

# --- Salt UI y su navegación ---
-keep class com.moriafly.salt.** { *; }
-dontwarn com.moriafly.salt.**

# --- Navigation 3: las claves de destino se guardan/restauran con kotlinx.serialization ---
-keep class com.projectdeathwish.remedy.ui.navigation.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static ** Companion;
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn kotlinx.serialization.**

# --- Reproducción en segundo plano (MediaSessionService declarado en el manifest) ---
-keep class com.projectdeathwish.remedy.audio.service.** { *; }
-keep class androidx.media3.session.** { *; }
-dontwarn androidx.media3.**

# --- DataStore (preferencias): su protobuf lite necesita conservar los campos de los mensajes ---
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# --- Enums (valueOf/values se usan al leer ajustes guardados) ---
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Avisos de librerías que referencian clases opcionales ---
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn org.jetbrains.annotations.**

# --- WorkManager + Room (WorkManager llega con Glance y arranca solo, con androidx.startup, al abrir la app) ---
# Error que arreglan: "Unable to get provider androidx.startup.InitializationProvider ... Failed to create an
# instance of androidx.work.impl.WorkDatabase". Room crea su base de datos por reflexión (WorkDatabase_Impl) y R8
# la recortaba o le quitaba el constructor.
-keep class * extends androidx.room.RoomDatabase { <init>(...); }
-keep class androidx.room.** { *; }
-keep class androidx.sqlite.** { *; }
-keep class androidx.work.** { *; }
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-dontwarn androidx.work.**
-dontwarn androidx.room.**

# --- androidx.startup: los inicializadores se instancian por reflexión desde el manifest ---
-keep class androidx.startup.** { *; }
-keep class * extends androidx.startup.Initializer { <init>(); }

# --- Room, WorkManager y App Startup (refuerzo: evita "Failed to create an instance of WorkDatabase" en release) ---
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
-keep class androidx.work.** { *; }
-keep class androidx.startup.** { *; }
