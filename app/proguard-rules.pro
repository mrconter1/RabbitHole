# Keep Moshi generated adapters and model fields
-keep class com.rabbithole.app.data.remote.model.** { *; }
-keepclassmembers class ** {
    @com.squareup.moshi.Json <fields>;
}
