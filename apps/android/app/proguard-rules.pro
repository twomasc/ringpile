# The Rust core is called by name, through JNA and the generated bindings: nothing in the Kotlin
# code shows R8 that they are used.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# A crash log from the phone has to be readable.
-keepattributes SourceFile,LineNumberTable
