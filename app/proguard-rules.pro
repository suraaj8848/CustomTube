# The engine looks up its own classes by name (Retrofit, JsonPath, annotations), so it stays whole.
# What shrinks is the rest: Compose, icons, player parts that are not used.
-dontobfuscate
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable
-keep class com.liskovsoft.** { *; }
-keep interface com.liskovsoft.** { *; }
-keep class com.eclipsesource.** { *; }
-keep class com.jayway.jsonpath.** { *; }
-keep class net.minidev.** { *; }
-keep class org.ow2.** { *; }
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keep class com.google.protobuf.** { *; }
-keep class app.vidora.newtube.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn com.jayway.jsonpath.**
-dontwarn retrofit2.**
-dontwarn org.slf4j.**
-dontwarn net.minidev.**
-dontwarn javax.**
-dontwarn java.beans.**
# Only used on Windows.
-dontwarn com.sun.jna.**
-dontwarn lombok.**
