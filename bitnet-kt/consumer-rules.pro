# Proguard rules specific to bitnet-kt library
-keep class com.bit.bitnet.** { *; }
-keep interface com.bit.bitnet.** { *; }
-keepclassmembers class com.bit.bitnet.** {
    native <methods>;
    public <methods>;
    public <fields>;
}
