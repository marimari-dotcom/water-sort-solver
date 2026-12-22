# Keep the entry points of the Accessibility Service
-keep class com.example.watersort.SolverService { *; }
-keep class com.example.watersort.MainActivity { *; }

# Keep necessary Android components
-keepclassmembers class * extends android.app.Service {
    public <init>(...);
}

# Obfuscation settings
-repackageclasses ''
-allowaccessmodification
-optimizations !code/simplification/arithmetic,!code/simplification/cast,!field/*,!class/merging/*
